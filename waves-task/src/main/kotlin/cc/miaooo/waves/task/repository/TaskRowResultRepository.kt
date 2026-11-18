package cc.miaooo.waves.task.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.task.entity.TaskRowResult

interface TaskRowResultRepository : Repository<TaskRowResult, Long> {

    fun saveAll(rows: List<TaskRowResult>)

    fun findByTaskIdOrderByRowIndex(taskId: Long): List<TaskRowResult>

    fun findByTaskIdAndRowIndex(taskId: Long, rowIndex: Int): TaskRowResult?

    fun deleteByTaskId(taskId: Long)
}
