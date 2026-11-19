package cc.miaooo.waves.task.repository.jpa

import cc.miaooo.waves.task.entity.TaskRowResult
import cc.miaooo.waves.task.repository.TaskRowResultRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Spring Data JPA 查询接口（仅供 Adapter 内部委托使用）。
 * 不直接实现 TaskRowResultRepository 的原因同 [JpaTaskRepositoryInner] 注释：
 * findById 的 Optional 与 T? 签名冲突，经 Adapter 委托解决。
 */
interface JpaTaskRowResultRepositoryInner : JpaRepository<TaskRowResult, Long> {
    fun findByTaskIdOrderByRowIndex(taskId: Long): List<TaskRowResult>
    fun findByTaskIdAndRowIndex(taskId: Long, rowIndex: Int): TaskRowResult?
    fun deleteByTaskId(taskId: Long)
}

@Repository
@Profile("db")
class JpaTaskRowResultRepositoryAdapter(
    private val inner: JpaTaskRowResultRepositoryInner,
) : TaskRowResultRepository {

    override fun save(entity: TaskRowResult): TaskRowResult = inner.save(entity)

    override fun saveAll(rows: List<TaskRowResult>) {
        inner.saveAll(rows)
    }

    override fun findById(id: Long): TaskRowResult? = inner.findById(id).orElse(null)

    override fun findAll(): List<TaskRowResult> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<TaskRowResult> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByTaskIdOrderByRowIndex(taskId: Long): List<TaskRowResult> =
        inner.findByTaskIdOrderByRowIndex(taskId)

    override fun findByTaskIdAndRowIndex(taskId: Long, rowIndex: Int): TaskRowResult? =
        inner.findByTaskIdAndRowIndex(taskId, rowIndex)

    // Spring Data 的 deleteBy 派生方法需要事务；仓储层不加 @Transactional（与 JpaTaskRepositoryAdapter 一致），
    // 由调用方（TaskService.delete / ImportExecutor 短事务）界定事务边界
    @Transactional
    override fun deleteByTaskId(taskId: Long) {
        inner.deleteByTaskId(taskId)
    }
}
