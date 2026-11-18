package cc.miaooo.waves.task.service.executor

import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.handler.HandlerRegistry
import cc.miaooo.waves.task.repository.TaskRepository
import cc.miaooo.waves.task.sheet.SheetFramework
import cc.miaooo.waves.task.storage.TaskStorage
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

/**
 * 导出任务执行器：query → render → 上传产物。
 */
@Component
@Transactional
class ExportExecutor(
    private val taskRepository: TaskRepository,
    private val storage: TaskStorage,
    private val handlerRegistry: HandlerRegistry,
    private val sheetFramework: SheetFramework,
    private val objectMapper: ObjectMapper,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun run(taskCode: String) {
        val task = taskRepository.findByCode(taskCode) ?: return
        try {
            task.status = TaskStatus.RUNNING
            task.startedAt = LocalDateTime.now()
            taskRepository.save(task)

            val exporter = handlerRegistry.exporterOrNull(task.type) ?: sheetFramework.exporter(task.type)
            val params: Map<String, String> = parseParams(task.paramsJson)

            val rows = exporter.query(params)
            task.totalRows = rows.size
            taskRepository.save(task)

            val out = ByteArrayOutputStream()
            exporter.render(rows, out)
            val key = storage.generateKey(task.taskCode, "output")
            task.outputFileUrl = ByteArrayInputStream(out.toByteArray()).use {
                storage.upload(it, key)
            }
            task.processedRows = rows.size
            task.status = TaskStatus.SUCCESS
            task.finishedAt = LocalDateTime.now()
            taskRepository.save(task)
            log.info("export task done: code={}, rows={}", taskCode, rows.size)
        } catch (e: Exception) {
            log.warn("export task $taskCode failed", e)
            task.status = TaskStatus.FAILED
            task.finishedAt = LocalDateTime.now()
            task.errorMessage = e.message ?: e::class.simpleName
            taskRepository.save(task)
        }
    }

    private fun parseParams(json: String): Map<String, String> {
        if (json.isBlank()) return emptyMap()
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            objectMapper.readValue(json, Map::class.java) as Map<String, String>
        }.getOrDefault(emptyMap())
    }
}
