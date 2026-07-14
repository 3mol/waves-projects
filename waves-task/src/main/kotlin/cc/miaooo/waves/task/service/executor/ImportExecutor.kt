package cc.miaooo.waves.task.service.executor

import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.excel.FailureReportWriter
import cc.miaooo.waves.task.handler.HandlerRegistry
import cc.miaooo.waves.task.handler.ImportRowResult
import cc.miaooo.waves.task.repository.TaskRepository
import cc.miaooo.waves.task.storage.TaskStorage
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

/**
 * 导入任务执行器：六步编排。
 *
 * 1. PENDING → RUNNING
 * 2. 下载 input 文件
 * 3. parse
 * 4. validate（分流 fatal / non-fatal）
 * 5. 逐行 execute
 * 6. 汇总状态 + 生成失败报告
 *
 * 任何阶段异常都吸收为 FAILED，写入 [Task.errorMessage]。
 */
@Component
@Transactional
class ImportExecutor(
    private val taskRepository: TaskRepository,
    private val storage: TaskStorage,
    private val handlerRegistry: HandlerRegistry,
    private val objectMapper: ObjectMapper,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @Suppress("UNCHECKED_CAST")
    fun <T> run(taskCode: String) {
        val task = taskRepository.findByCode(taskCode)
            ?: error("task not found: $taskCode")

        val importer = runCatching { handlerRegistry.importer<T>(task.type) }
            .getOrElse {
                fail(task, "Importer 未注册: ${task.type}")
                return
            }

        try {
            task.status = TaskStatus.RUNNING
            task.startedAt = LocalDateTime.now()
            taskRepository.save(task)

            val rawRecords = ArrayList<FailureReportWriter.Record>()

            // step 2: download
            val inputBytes = storage.download(task.inputFileUrl ?: error("no inputFileUrl"))
                .use { it.readAllBytes() }

            // step 3: parse
            val rows: List<T> = ByteArrayInputStream(inputBytes).use {
                runCatching { importer.parse(it) }
                    .getOrElse { e ->
                        recordFatalParse(task, rawRecords, e)
                        writeReport(task, rawRecords)
                        fail(task, "parse 失败: ${e.message}")
                        return
                    }
            }

            task.totalRows = rows.size
            taskRepository.save(task)

            if (rows.isEmpty()) {
                succeed(task)
                return
            }

            // step 4: validate
            val violations = runCatching { importer.validate(rows) }
                .getOrElse { e ->
                    fail(task, "validate 抛异常: ${e.message}")
                    return
                }

            val fatalViolations = violations.filter { it.fatal }
            if (fatalViolations.isNotEmpty()) {
                fatalViolations.forEach { v ->
                    rawRecords.add(
                        FailureReportWriter.Record(
                            rowIndex = v.rowIndex,
                            field = v.field,
                            stage = FailureReportWriter.Stage.VALIDATE,
                            raw = null,
                            reason = v.reason,
                        ),
                    )
                }
                writeReport(task, rawRecords)
                fail(task, "fatal 校验失败：" + fatalViolations.joinToString("; ") { it.reason })
                return
            }

            val invalidByRow = violations.filter { !it.fatal }.groupBy { it.rowIndex }
            invalidByRow.values.flatten().forEach { v ->
                rawRecords.add(
                    FailureReportWriter.Record(
                        rowIndex = v.rowIndex,
                        field = v.field,
                        stage = FailureReportWriter.Stage.VALIDATE,
                        raw = serialize(rows.getOrNull(v.rowIndex - 2)),  // xlsx 数据行从 2 起，List 索引从 0
                        reason = v.reason,
                    ),
                )
            }

            // step 5: execute（仅校验通过的行）
            val invalidRowIndices = invalidByRow.keys
            for ((listIndex, row) in rows.withIndex()) {
                val xlsxRowNum = listIndex + 2  // 数据从 xlsx 第 2 行起
                if (xlsxRowNum in invalidRowIndices) continue
                if (taskRepository.findByCode(taskCode)!!.status == TaskStatus.CANCELLED) {
                    log.info("task {} cancelled mid-flight", taskCode)
                    return
                }

                val result = runCatching { importer.execute(row) }
                    .getOrElse { e ->
                        ImportRowResult.Failure(e.message ?: e::class.simpleName ?: "unknown")
                    }
                task.processedRows++
                when (result) {
                    is ImportRowResult.Success -> Unit
                    is ImportRowResult.Failure -> {
                        task.failedRows++
                        rawRecords.add(
                            FailureReportWriter.Record(
                                rowIndex = xlsxRowNum,
                                field = null,
                                stage = FailureReportWriter.Stage.EXECUTE,
                                raw = serialize(row),
                                reason = result.reason,
                            ),
                        )
                    }
                }
                taskRepository.save(task)
            }

            // step 6: summarize
            if (rawRecords.isNotEmpty()) writeReport(task, rawRecords)
            val status = when {
                task.failedRows == 0 -> TaskStatus.SUCCESS
                task.failedRows == task.totalRows -> TaskStatus.FAILED
                else -> TaskStatus.PARTIAL_SUCCESS
            }
            task.status = status
            task.finishedAt = LocalDateTime.now()
            if (status == TaskStatus.FAILED) {
                task.errorMessage = "全部 ${task.totalRows} 行失败"
            }
            taskRepository.save(task)
            log.info(
                "import task done: code={}, total={}, processed={}, failed={}, status={}",
                taskCode, task.totalRows, task.processedRows, task.failedRows, status,
            )
        } catch (e: Exception) {
            log.warn("import task $taskCode crashed", e)
            fail(task, e.message ?: e::class.simpleName ?: "unknown")
        }
    }

    private fun recordFatalParse(task: Task, records: ArrayList<FailureReportWriter.Record>, e: Throwable) {
        records.add(
            FailureReportWriter.Record(
                rowIndex = -1,
                field = null,
                stage = FailureReportWriter.Stage.VALIDATE,
                raw = null,
                reason = "parse 失败: ${e.message}",
            ),
        )
        task.totalRows = 0
    }

    private fun writeReport(task: Task, records: List<FailureReportWriter.Record>) {
        if (records.isEmpty()) return
        val out = ByteArrayOutputStream()
        FailureReportWriter.write(out, records)
        val key = storage.generateKey(task.taskCode, "failure-report")
        task.outputFileUrl = ByteArrayInputStream(out.toByteArray()).use {
            storage.upload(it, key)
        }
    }

    private fun serialize(row: Any?): String? {
        if (row == null) return null
        return runCatching { objectMapper.writeValueAsString(row) }.getOrNull()
    }

    private fun succeed(task: Task) {
        task.status = TaskStatus.SUCCESS
        task.finishedAt = LocalDateTime.now()
        taskRepository.save(task)
    }

    private fun fail(task: Task, message: String) {
        task.status = TaskStatus.FAILED
        task.finishedAt = LocalDateTime.now()
        task.errorMessage = message
        taskRepository.save(task)
    }
}
