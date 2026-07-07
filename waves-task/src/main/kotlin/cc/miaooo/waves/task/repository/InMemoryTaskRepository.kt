package cc.miaooo.waves.task.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryTaskRepository : InMemoryRepository<Task>(), TaskRepository {

    override fun findByCode(code: String): Task? =
        store.values.find { it.taskCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.taskCode == code }

    override fun list(category: TaskCategory?, status: TaskStatus?): List<Task> =
        store.values.filter { task ->
            (category == null || task.category == category) &&
                (status == null || task.status == status)
        }
}
