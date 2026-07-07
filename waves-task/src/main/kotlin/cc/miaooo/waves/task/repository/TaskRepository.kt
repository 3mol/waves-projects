package cc.miaooo.waves.task.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus

interface TaskRepository : Repository<Task, Long> {

    fun findByCode(code: String): Task?

    fun existsByCode(code: String): Boolean

    fun list(
        category: TaskCategory?,
        status: TaskStatus?,
    ): List<Task>
}
