package cc.miaooo.waves.order.repository.jpa

import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.repository.SalesOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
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
    fun findByStatusIn(statuses: List<SalesOrderStatus>, pageable: Pageable): Page<SalesOrder>
    fun findByShopCode(shopCode: String, pageable: Pageable): Page<SalesOrder>
    fun findByShopCodeAndStatusIn(
        shopCode: String,
        statuses: List<SalesOrderStatus>,
        pageable: Pageable,
    ): Page<SalesOrder>
    fun findByShopCodeAndStatus(shopCode: String, status: SalesOrderStatus): List<SalesOrder>
    fun countByStatus(status: SalesOrderStatus): Long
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

    override fun findByStatusIn(
        statuses: List<SalesOrderStatus>,
        pageable: Pageable,
    ): Page<SalesOrder> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        return inner.findByStatusIn(statuses, pageable)
    }

    override fun findByFilter(
        shopCode: String?,
        statuses: List<SalesOrderStatus>?,
        pageable: Pageable,
    ): Page<SalesOrder> {
        if (statuses != null && statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val normalizedShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        return when {
            normalizedShop != null && statuses != null ->
                inner.findByShopCodeAndStatusIn(normalizedShop, statuses, pageable)
            normalizedShop != null ->
                inner.findByShopCode(normalizedShop, pageable)
            statuses != null ->
                inner.findByStatusIn(statuses, pageable)
            else ->
                inner.findAll(pageable)
        }
    }

    override fun countByStatus(status: SalesOrderStatus): Long = inner.countByStatus(status)

    override fun findByShopCodeAndStatus(shopCode: String, status: SalesOrderStatus): List<SalesOrder> =
        inner.findByShopCodeAndStatus(shopCode.trim().uppercase(), status)

    /**
     * 原子创建（#23）：先查已存在则返回之；否则插入。
     * 并发窗口内两个事务同时插入同码记录时，只有一个成功，另一个在
     * saveAndFlush 处撞 sales_order_code 唯一约束（idx_sales_order_code），
     * 翻译为 BusinessException(SALES_ORDER_CODE_DUPLICATE) 而非裸
     * DataIntegrityViolationException（后者会变成 500）。
     * 注意：撞约束后当前事务已被数据库中止（PG），不得在本事务内继续查询，
     * 直接上抛让 @Transactional 回滚、调用方按业务码处理。
     */
    override fun saveIfAbsent(entity: SalesOrder): SalesOrder {
        inner.findBySalesOrderCode(entity.salesOrderCode)?.let { return it }
        return try {
            inner.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            throw BusinessException(
                BusinessException.SALES_ORDER_CODE_DUPLICATE,
                "销售订单编码已存在: ${entity.salesOrderCode}",
                e
            )
        }
    }
}
