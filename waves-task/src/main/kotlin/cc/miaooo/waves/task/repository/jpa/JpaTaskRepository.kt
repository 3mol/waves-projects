package cc.miaooo.waves.task.repository.jpa

import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.repository.TaskRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

/**
 * Spring Data JPA 查询接口（仅供 Adapter 内部委托使用）。
 *
 * 注意：不直接实现 TaskRepository——JpaRepository.findById 返回 Optional<T>，
 * 与我们的 Repository<T,ID>.findById 返回 T? 在 Kotlin 中签名冲突。
 * 通过 [JpaTaskRepositoryAdapter] 委托解决。
 */
interface JpaTaskRepositoryInner : JpaRepository<Task, Long> {
    fun findByTaskCode(code: String): Task?
    fun existsByTaskCode(code: String): Boolean
    fun findByCategoryAndStatus(category: TaskCategory, status: TaskStatus): List<Task>
    fun findByCategory(category: TaskCategory): List<Task>
    fun findByStatus(status: TaskStatus): List<Task>
}

/**
 * DB profile 下的 TaskRepository 实现：委托给 [JpaTaskRepositoryInner]。
 */
@Repository
@Profile("db")
class JpaTaskRepositoryAdapter(
    private val inner: JpaTaskRepositoryInner,
) : TaskRepository {

    override fun save(entity: Task): Task = inner.save(entity)

    override fun findById(id: Long): Task? = inner.findById(id).orElse(null)

    override fun findAll(): List<Task> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Task> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): Task? = inner.findByTaskCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByTaskCode(code)

    override fun list(category: TaskCategory?, status: TaskStatus?): List<Task> = when {
        category != null && status != null -> inner.findByCategoryAndStatus(category, status)
        category != null -> inner.findByCategory(category)
        status != null -> inner.findByStatus(status)
        else -> inner.findAll()
    }
}
