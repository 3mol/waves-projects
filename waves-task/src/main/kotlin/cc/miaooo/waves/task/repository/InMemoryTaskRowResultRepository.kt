package cc.miaooo.waves.task.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.task.entity.TaskRowResult
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryTaskRowResultRepository : InMemoryRepository<TaskRowResult>(), TaskRowResultRepository {

    override fun saveAll(rows: List<TaskRowResult>) {
        rows.forEach { save(it) }
    }

    override fun findByTaskIdOrderByRowIndex(taskId: Long): List<TaskRowResult> =
        store.values.filter { it.taskId == taskId }.sortedBy { it.rowIndex }

    override fun findByTaskIdAndRowIndex(taskId: Long, rowIndex: Int): TaskRowResult? =
        store.values.find { it.taskId == taskId && it.rowIndex == rowIndex }

    override fun deleteByTaskId(taskId: Long) {
        store.values.filter { it.taskId == taskId }.forEach { store.remove(it.id) }
    }
}
