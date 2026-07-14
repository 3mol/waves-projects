package cc.miaooo.waves.task.service.executor

import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.handler.HandlerRegistry
import cc.miaooo.waves.task.repository.TaskRepository
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 后台任务执行器：直接 run，SUCCESS / FAILED 二态。
 */
@Component
@Transactional
class BackgroundExecutor(
    private val taskRepository: TaskRepository,
    private val handlerRegistry: HandlerRegistry,
    private val objectMapper: ObjectMapper,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun run(taskCode: String) {
        val task = taskRepository.findByCode(taskCode) ?: return
        try {
            task.status = TaskStatus.RUNNING
            task.startedAt = LocalDateTime.now()
            taskRepository.save(task)

            val job = handlerRegistry.job(task.type)
            val params = parseParams(task.paramsJson)
            val result = job.run(params)

            task.status = if (result.ok) TaskStatus.SUCCESS else TaskStatus.FAILED
            if (!result.ok) task.errorMessage = result.message
            task.finishedAt = LocalDateTime.now()
            taskRepository.save(task)
            log.info("background task done: code={}, ok={}", taskCode, result.ok)
        } catch (e: Exception) {
            log.warn("background task $taskCode failed", e)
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
