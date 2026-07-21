package cc.miaooo.waves.order.repository.jpa

import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.repository.SalesOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

/**
 * Spring Data JPA 查询接口（仅供 Adapter 内部委托使用）。
 *
 * 注意：不直接实现 SalesOrderRepository——JpaRepository.findById 返回 Optional<T>，
 * 与我们的 Repository<T,ID>.findById 返回 T? 在 Kotlin 中签名冲突（同名不同返回类型）。
 * 通过 [JpaSalesOrderRepositoryAdapter] 委托解决。
 */
interface JpaSalesOrderRepositoryInner : JpaRepository<SalesOrder, Long> {
    fun findBySalesOrderCode(code: String): SalesOrder?
    fun existsBySalesOrderCode(code: String): Boolean
}

/**
 * DB profile 下的 SalesOrderRepository 实现：委托给 [JpaSalesOrderRepositoryInner]。
 *
 * Optional<T> → T? 的转换在此层完成；服务层依赖 SalesOrderRepository 接口，对存储层无感知。
 */
@Repository
@Profile("db")
class JpaSalesOrderRepositoryAdapter(
    private val inner: JpaSalesOrderRepositoryInner,
) : SalesOrderRepository {

    override fun save(entity: SalesOrder): SalesOrder = inner.save(entity)

    override fun findById(id: Long): SalesOrder? = inner.findById(id).orElse(null)

    override fun findAll(): List<SalesOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<SalesOrder> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): SalesOrder? = inner.findBySalesOrderCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsBySalesOrderCode(code)
}
