package cc.miaooo.waves.task.service

import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.repository.TaskRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component
import java.time.LocalDateTime

/**
 * 启动恢复：进程崩溃/重启后，db profile 里持久化的 PENDING/RUNNING 任务
 * 没有任何执行者，会永远停在 RUNNING/PENDING。启动时统一置 FAILED
 * （errorMessage 注明「服务重启中断」），由调用方重新提交。
 */
@Component
class TaskStartupRecovery(
    private val taskRepository: TaskRepository,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments?) {
        val leftovers = taskRepository.list(null, TaskStatus.PENDING) +
            taskRepository.list(null, TaskStatus.RUNNING)
        if (leftovers.isEmpty()) return
        leftovers.forEach { task ->
            task.status = TaskStatus.FAILED
            task.errorMessage = "服务重启中断"
            task.finishedAt = LocalDateTime.now()
            taskRepository.save(task)
        }
        log.warn("启动恢复：{} 个 PENDING/RUNNING 任务置为 FAILED（服务重启中断）", leftovers.size)
    }
}
