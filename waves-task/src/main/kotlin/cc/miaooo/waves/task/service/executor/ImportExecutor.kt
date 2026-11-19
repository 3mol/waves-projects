package cc.miaooo.waves.task.service.executor

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.task.enum.RowStatus
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.excel.FailureReportWriter
import cc.miaooo.waves.task.handler.HandlerRegistry
import cc.miaooo.waves.task.handler.ImportRowResult
import cc.miaooo.waves.task.handler.Importer
import cc.miaooo.waves.task.handler.Violation
import cc.miaooo.waves.task.repository.TaskRepository
import cc.miaooo.waves.task.repository.TaskRowResultRepository
import cc.miaooo.waves.task.service.TaskCancellationRegistry
import cc.miaooo.waves.task.sheet.ResultWorkbookWriter
import cc.miaooo.waves.task.sheet.SheetFramework
import cc.miaooo.waves.task.storage.TaskStorage
import cc.miaooo.waves.task.entity.TaskRowResult
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

/**
 * 导入任务执行器：八步编排。
 *
 * 1. PENDING → RUNNING
 * 2. 下载 input 文件
 * 3. parse（成功后初始化行级明细 PENDING）
 * 4. validate（本地表格式规则：必填/类型/表内联合唯一）
 * 4.5 precheck（远端业务校验：数据源的保存前校验接口，与保存共用同一规则实现）
 *    —— validate+precheck 任意违规 → 整单闸门：一行不执行，终态 FAILED
 * 5. 逐行 execute（行级明细同步更新 SUCCESS/FAILED）
 * 6. 汇总状态 + 生成失败报告
 *
 * 事务边界：**不持有类级长事务**（旧实现一个事务从下载跑到汇总——写回 RUNNING
 * 即占住 task 行锁直到结束，另一线程的 cancel() UPDATE 阻塞在 Postgres 行锁上；
 * 且持久化上下文缓存实体使逐行取消检查永远读不到已提交的 CANCELLED）。
 * 现在每个阶段/每行的状态写回都是独立的 REQUIRES_NEW 短事务、写前重新加载，
 * 不覆盖并发 cancel 写入的终态；无事务管理器（in-memory）时退化为直接执行。
 *
 * 取消：内存标记（[TaskCancellationRegistry]，cancel() 同步置位）优先，
 * 新事务重读兜底。
 *
 * 任何阶段异常都吸收为 FAILED，写入 Task.errorMessage。
 *
 * 行级 save 副作用（如 GenericRestImporter 逐行调 save 接口）按行记录执行结果
 * （processedRows/failedRows + 行级明细 + 失败报告 xlsx），失败行不中断整体导入、
 * 汇总可查；逐行进度即时提交，进程崩溃后已执行行的记录不随长事务回滚丢失。
 */
@Component
class ImportExecutor(
    private val taskRepository: TaskRepository,
    private val taskRowResultRepository: TaskRowResultRepository,
    private val storage: TaskStorage,
    private val handlerRegistry: HandlerRegistry,
    private val sheetFramework: SheetFramework,
    private val objectMapper: ObjectMapper,
    private val cancellationRegistry: TaskCancellationRegistry,
    @Value("\${waves.task.import.max-rows:1000}") private val maxRows: Int,
    txManagerProvider: ObjectProvider<PlatformTransactionManager>,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    private val txTemplate: TransactionTemplate? = txManagerProvider.ifAvailable?.let {
        TransactionTemplate(it).apply {
            propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
        }
    }

    private fun <R> inTx(block: () -> R): R = txTemplate?.execute { block() } ?: block()

    private fun load(taskCode: String) = taskRepository.findByCode(taskCode)

    @Suppress("UNCHECKED_CAST")
    fun <T> run(taskCode: String) {
        try {
            doRun<T>(taskCode)
        } finally {
            cancellationRegistry.clear(taskCode)
        }
    }

    private fun <T> doRun(taskCode: String) {
        val task = inTx { load(taskCode) }
            ?: throw BusinessException(BusinessException.TASK_NOT_FOUND, "任务不存在: $taskCode")

        val importer = runCatching {
            @Suppress("UNCHECKED_CAST")
            handlerRegistry.importerOrNull<T>(task.type) ?: sheetFramework.importer(task.type) as Importer<T>
        }
            .getOrElse {
                fail(taskCode, "Importer 未注册: ${task.type}")
                return
            }

        try {
            // step 1: RUNNING（独立短事务提交，从此不再持有 task 行锁）
            inTx {
                load(taskCode)?.let {
                    it.status = TaskStatus.RUNNING
                    it.startedAt = LocalDateTime.now()
                    taskRepository.save(it)
                }
            }

            val rawRecords = ArrayList<FailureReportWriter.Record>()

            // step 2: download
            val inputBytes = storage.download(task.inputFileUrl ?: error("no inputFileUrl"))
                .use { it.readAllBytes() }

            // step 3: parse
            val rows: List<T> = ByteArrayInputStream(inputBytes).use {
                runCatching { importer.parse(it) }
                    .getOrElse { e ->
                        recordFatalParse(taskCode, rawRecords, e)
                        writeReport(taskCode, rawRecords)
                        fail(taskCode, "parse 失败: ${e.message}")
                        return
                    }
            }

            inTx {
                load(taskCode)?.let {
                    it.totalRows = rows.size
                    taskRepository.save(it)
                }
            }

            // 行数闸门：multipart 文件路径的兜底（import-rows 在 controller 层已拦），
            // 防止超大文件拖垮行级明细写入
            if (rows.size > maxRows) {
                fail(taskCode, "行数超上限: ${rows.size} > $maxRows")
                return
            }

            if (rows.isEmpty()) {
                succeed(taskCode)
                return
            }

            // 声明式模板（GenericRestImporter）时，结果文件为"原表 + 失败原因列"
            val resultHeaders = importer.headerNames()
            val resultRows: MutableList<ResultWorkbookWriter.OutcomeRow>? =
                if (resultHeaders != null) rows.mapNotNullTo(ArrayList()) { importer.rowCells(it)?.let { c -> ResultWorkbookWriter.OutcomeRow(c, ArrayList()) } } else null

            // 行级明细：parse 后初始化 PENDING（前端轮询展示行数据与「预检查状态」列）
            writePendingRows(task.id, rows, resultHeaders, importer)

            // step 4: validate（本地表格式规则：必填 / 类型 / 表内联合唯一）
            val violations = runCatching { importer.validate(rows) }
                .getOrElse { e ->
                    fail(taskCode, "validate 抛异常: ${e.message}")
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
                writeReport(taskCode, rawRecords)
                fail(taskCode, "fatal 校验失败：" + fatalViolations.joinToString("; ") { it.reason })
                return
            }

            // step 4.5: precheck（远端业务校验：调数据源的保存前校验接口，与保存共用同一规则）
            val precheckViolations = runCatching { importer.precheck(rows) }
                .getOrElse { e ->
                    fail(taskCode, "precheck 抛异常: ${e.message}")
                    return
                }

            val allViolations = violations.filter { !it.fatal } + precheckViolations
            val invalidByRow = allViolations.groupBy { it.rowIndex }

            // 行级明细：预检查结论——违规行 SKIPPED（带原因），其余行 CHECKED（已检查·待导入）
            markRowsAfterPrecheck(task.id, allViolations)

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
                appendReason(resultRows, v.rowIndex, FailureReportWriter.Stage.VALIDATE, v.field, v.reason)
            }

            // 整单闸门（需求语义「任意一个有问题都会禁止导入」）：
            // 预检查有任意违规 → 一行都不执行，直接终态 FAILED，用户修正后重新发起
            if (allViolations.isNotEmpty()) {
                writePrecheckBlockedResult(taskCode, resultHeaders, resultRows, rawRecords, invalidByRow.keys.size)
                log.info(
                    "import task blocked by precheck: code={}, total={}, violationRows={}",
                    taskCode, rows.size, invalidByRow.keys.size,
                )
                return
            }

            // step 5: execute（预检查全过，逐行保存）
            for ((listIndex, row) in rows.withIndex()) {
                val xlsxRowNum = listIndex + 2  // 数据从 xlsx 第 2 行起
                if (isCancelled(taskCode)) {
                    log.info("task {} cancelled mid-flight", taskCode)
                    // 并发窗口内行进度写回可能覆盖 cancel 的终态：补写回 CANCELLED
                    markCancelledIfNotTerminal(taskCode)
                    return
                }

                val result = runCatching { importer.execute(row) }
                    .getOrElse { e ->
                        ImportRowResult.Failure(e.message ?: e::class.simpleName ?: "unknown")
                    }
                inTx {
                    load(taskCode)?.let {
                        it.processedRows++
                        if (result is ImportRowResult.Failure) it.failedRows++
                        taskRepository.save(it)
                    }
                    markRowExecuted(task.id, xlsxRowNum, result)
                }
                if (result is ImportRowResult.Failure) {
                    rawRecords.add(
                        FailureReportWriter.Record(
                            rowIndex = xlsxRowNum,
                            field = null,
                            stage = FailureReportWriter.Stage.EXECUTE,
                            raw = serialize(row),
                            reason = result.reason,
                        ),
                    )
                    appendReason(resultRows, xlsxRowNum, FailureReportWriter.Stage.EXECUTE, null, result.reason)
                }
            }

            // step 6: summarize（独立事务重读，不覆盖并发写入的 CANCELLED）
            if (rawRecords.isNotEmpty()) {
                if (resultHeaders != null && resultRows != null) writeResultWorkbook(taskCode, resultHeaders, resultRows)
                else writeReport(taskCode, rawRecords)
            }
            inTx {
                val t = load(taskCode) ?: return@inTx
                if (t.status == TaskStatus.CANCELLED || cancellationRegistry.isCancelled(taskCode)) return@inTx
                val status = when {
                    t.failedRows == 0 -> TaskStatus.SUCCESS
                    t.failedRows == t.totalRows -> TaskStatus.FAILED
                    else -> TaskStatus.PARTIAL_SUCCESS
                }
                t.status = status
                t.finishedAt = LocalDateTime.now()
                if (status == TaskStatus.FAILED) {
                    t.errorMessage = "全部 ${t.totalRows} 行失败"
                }
                taskRepository.save(t)
                log.info(
                    "import task done: code={}, total={}, processed={}, failed={}, status={}",
                    taskCode, t.totalRows, t.processedRows, t.failedRows, status,
                )
            }
        } catch (e: Exception) {
            log.warn("import task $taskCode crashed", e)
            fail(taskCode, e.message ?: e::class.simpleName ?: "unknown")
        }
    }

    /**
     * 行级明细初始化：parse 后逐行写 PENDING。仅在声明式 importer（headerNames 非空，
     * 行与 xlsx 行号对齐）时写入；行数据 payload 以 header 为 key（前端编辑表格同构）。
     */
    private fun <T> writePendingRows(taskId: Long?, rows: List<T>, resultHeaders: List<String>?, importer: Importer<T>) {
        if (taskId == null || resultHeaders == null) return
        val headers = resultHeaders.dropLast(1)  // 去掉追加的「失败原因」列
        val records = rows.mapIndexed { i, row ->
            TaskRowResult().apply {
                this.taskId = taskId
                rowIndex = i + 2
                rowKey = importer.rowKey(row)
                status = RowStatus.PENDING
                payload = runCatching {
                    objectMapper.writeValueAsString(headers.zip(importer.rowCells(row) ?: emptyList<Any?>()).toMap())
                }.getOrNull()
            }
        }
        inTx {
            // delete-then-insert 幂等：防止残留（TaskStartupRecovery 不会重调度，此处为防御）
            taskRowResultRepository.deleteByTaskId(taskId)
            taskRowResultRepository.saveAll(records)
        }
    }

    /** 行级明细：预检查结论——违规行 SKIPPED（本地 VALIDATE / 远端 PRECHECK + 原因），其余行 CHECKED。 */
    private fun markRowsAfterPrecheck(taskId: Long?, allViolations: List<Violation>) {
        if (taskId == null) return
        val byRow = allViolations.groupBy { it.rowIndex }
        inTx {
            taskRowResultRepository.findByTaskIdOrderByRowIndex(taskId).forEach { r ->
                val vs = byRow[r.rowIndex]
                if (vs != null) {
                    r.status = RowStatus.SKIPPED
                    r.stage = if (vs.any { it.kind == Violation.KIND_REMOTE }) "PRECHECK" else "VALIDATE"
                    r.errorMessage = vs.joinToString("；") { it.reason }.take(1024)
                } else {
                    r.status = RowStatus.CHECKED
                }
                taskRowResultRepository.save(r)
            }
        }
    }

    /** 行级明细：单行执行结果落库（在 execute 循环的每行短事务内调用）。 */
    private fun markRowExecuted(taskId: Long?, xlsxRowNum: Int, result: ImportRowResult) {
        if (taskId == null) return
        taskRowResultRepository.findByTaskIdAndRowIndex(taskId, xlsxRowNum)?.let {
            it.status = if (result is ImportRowResult.Failure) RowStatus.FAILED else RowStatus.SUCCESS
            it.stage = "EXECUTE"
            if (result is ImportRowResult.Failure) it.errorMessage = result.reason.take(1024)
            taskRowResultRepository.save(it)
        }
    }

    /** 整单闸门终态：不执行任何行，写结果文件 + FAILED（errorMessage 说明违规规模）。 */
    private fun writePrecheckBlockedResult(
        taskCode: String,
        resultHeaders: List<String>?,
        resultRows: MutableList<ResultWorkbookWriter.OutcomeRow>?,
        rawRecords: List<FailureReportWriter.Record>,
        violationRowCount: Int,
    ) {
        if (rawRecords.isNotEmpty()) {
            if (resultHeaders != null && resultRows != null) writeResultWorkbook(taskCode, resultHeaders, resultRows)
            else writeReport(taskCode, rawRecords)
        }
        inTx {
            val t = load(taskCode) ?: return@inTx
            if (t.isTerminal) return@inTx
            t.status = TaskStatus.FAILED
            t.processedRows = 0
            t.failedRows = violationRowCount
            t.errorMessage = "预检查未过：$violationRowCount 行违规，已阻止导入"
            t.finishedAt = LocalDateTime.now()
            taskRepository.save(t)
        }
    }

    /** 失败原因列回写：xlsxRowNum 对应 rows/listIndex 同序（resultRows 与 rows 同序构建）。 */
    private fun appendReason(        resultRows: MutableList<ResultWorkbookWriter.OutcomeRow>?,
        xlsxRowNum: Int,
        stage: FailureReportWriter.Stage,
        field: String?,
        reason: String,
    ) {
        val idx = xlsxRowNum - 2
        val row = resultRows?.getOrNull(idx) ?: return
        (row.reasons as MutableList<String>).add(
            buildString {
                append('[').append(stage.name).append("] ")
                if (!field.isNullOrBlank()) append("$field: ")
                append(reason)
            }
        )
    }

    private fun writeResultWorkbook(
        taskCode: String,
        headers: List<String>,
        rows: List<ResultWorkbookWriter.OutcomeRow>,
    ) {
        val out = ByteArrayOutputStream()
        ResultWorkbookWriter.write(out, headers, rows)
        val key = storage.generateKey(taskCode, "result")
        val url = ByteArrayInputStream(out.toByteArray()).use { storage.upload(it, key) }
        inTx {
            load(taskCode)?.let {
                it.outputFileUrl = url
                taskRepository.save(it)
            }
        }
    }

    private fun recordFatalParse(taskCode: String, records: ArrayList<FailureReportWriter.Record>, e: Throwable) {
        records.add(
            FailureReportWriter.Record(
                rowIndex = -1,
                field = null,
                stage = FailureReportWriter.Stage.VALIDATE,
                raw = null,
                reason = "parse 失败: ${e.message}",
            ),
        )
        inTx {
            load(taskCode)?.let {
                it.totalRows = 0
                taskRepository.save(it)
            }
        }
    }

    private fun writeReport(taskCode: String, records: List<FailureReportWriter.Record>) {
        if (records.isEmpty()) return
        val out = ByteArrayOutputStream()
        FailureReportWriter.write(out, records)
        val key = storage.generateKey(taskCode, "failure-report")
        val url = ByteArrayInputStream(out.toByteArray()).use {
            storage.upload(it, key)
        }
        inTx {
            load(taskCode)?.let {
                it.outputFileUrl = url
                taskRepository.save(it)
            }
        }
    }

    private fun serialize(row: Any?): String? {
        if (row == null) return null
        return runCatching { objectMapper.writeValueAsString(row) }.getOrNull()
    }

    private fun isCancelled(taskCode: String): Boolean =
        cancellationRegistry.isCancelled(taskCode) ||
            inTx { load(taskCode)?.status == TaskStatus.CANCELLED }

    private fun markCancelledIfNotTerminal(taskCode: String) {
        inTx {
            load(taskCode)?.let {
                if (!it.isTerminal) {
                    it.status = TaskStatus.CANCELLED
                    it.finishedAt = LocalDateTime.now()
                    taskRepository.save(it)
                }
            }
        }
    }

    private fun succeed(taskCode: String) {
        inTx {
            load(taskCode)?.let {
                it.status = TaskStatus.SUCCESS
                it.finishedAt = LocalDateTime.now()
                taskRepository.save(it)
            }
        }
    }

    private fun fail(taskCode: String, message: String) {
        inTx {
            load(taskCode)?.let {
                if (it.isTerminal) return@let  // 不覆盖已写入的终态（如并发 CANCELLED）
                it.status = TaskStatus.FAILED
                it.finishedAt = LocalDateTime.now()
                it.errorMessage = message
                taskRepository.save(it)
            }
        }
    }
}
