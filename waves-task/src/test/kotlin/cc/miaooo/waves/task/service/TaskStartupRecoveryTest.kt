package cc.miaooo.waves.task.service

import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.repository.InMemoryTaskRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * 启动恢复：崩溃/重启遗留的 PENDING/RUNNING 孤儿任务统一置 FAILED
 * （errorMessage 注明「服务重启中断」），终态任务不受影响。
 */
class TaskStartupRecoveryTest {

    @Test
    fun `orphan PENDING and RUNNING tasks are marked FAILED, terminal ones untouched`() {
        val repository = InMemoryTaskRepository()
        fun task(code: String, status: TaskStatus) = Task().apply {
            taskCode = code
            type = "importer.goods.sku"
            category = TaskCategory.IMPORT
            this.status = status
            paramsJson = "{}"
        }
        repository.save(task("T-PENDING", TaskStatus.PENDING))
        repository.save(task("T-RUNNING", TaskStatus.RUNNING))
        repository.save(task("T-SUCCESS", TaskStatus.SUCCESS))

        TaskStartupRecovery(repository).run(null)

        assertThat(repository.findByCode("T-PENDING")!!.status).isEqualTo(TaskStatus.FAILED)
        assertThat(repository.findByCode("T-PENDING")!!.errorMessage).contains("服务重启中断")
        assertThat(repository.findByCode("T-RUNNING")!!.status).isEqualTo(TaskStatus.FAILED)
        assertThat(repository.findByCode("T-RUNNING")!!.finishedAt).isNotNull()
        assertThat(repository.findByCode("T-SUCCESS")!!.status).isEqualTo(TaskStatus.SUCCESS)
    }

    @Test
    fun `nothing to recover is a no-op`() {
        val repository = InMemoryTaskRepository()

        TaskStartupRecovery(repository).run(null)

        assertThat(repository.list(null, null)).isEmpty()
    }
}
