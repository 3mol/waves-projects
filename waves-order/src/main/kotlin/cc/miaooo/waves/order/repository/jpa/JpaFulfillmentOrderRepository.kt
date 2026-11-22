package cc.miaooo.waves.order.repository.jpa

import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.repository.FulfillmentOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaFulfillmentOrderRepositoryInner : JpaRepository<FulfillmentOrder, Long> {
    fun findByFulfillmentOrderCode(code: String): FulfillmentOrder?
    fun existsByFulfillmentOrderCode(code: String): Boolean
    fun findBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder>
    fun findByStatusIn(statuses: List<FulfillmentStatus>, pageable: Pageable): Page<FulfillmentOrder>
    fun countByStatus(status: FulfillmentStatus): Long
}

@Repository
@Profile("db")
class JpaFulfillmentOrderRepositoryAdapter(
    private val inner: JpaFulfillmentOrderRepositoryInner,
) : FulfillmentOrderRepository {

    override fun save(entity: FulfillmentOrder): FulfillmentOrder = inner.save(entity)

    override fun findById(id: Long): FulfillmentOrder? = inner.findById(id).orElse(null)

    override fun findAll(): List<FulfillmentOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<FulfillmentOrder> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): FulfillmentOrder? = inner.findByFulfillmentOrderCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByFulfillmentOrderCode(code)

    override fun listBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder> =
        inner.findBySalesOrderCode(salesOrderCode)

    override fun findByStatusIn(
        statuses: List<FulfillmentStatus>,
        pageable: Pageable,
    ): Page<FulfillmentOrder> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        return inner.findByStatusIn(statuses, pageable)
    }

    override fun countByStatus(status: FulfillmentStatus): Long = inner.countByStatus(status)

    /**
     * 原子创建（#23）：并发撞 fulfillment_order_code 唯一约束时翻译为
     * BusinessException(FULFILLMENT_CODE_DUPLICATE)。撞约束后事务已被数据库
     * 中止，直接上抛回滚，不得在本事务内继续查询。
     */
    override fun saveIfAbsent(entity: FulfillmentOrder): FulfillmentOrder {
        inner.findByFulfillmentOrderCode(entity.fulfillmentOrderCode)?.let { return it }
        return try {
            inner.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            throw BusinessException(
                BusinessException.FULFILLMENT_CODE_DUPLICATE,
                "履约单编码已存在: ${entity.fulfillmentOrderCode}",
                e
            )
        }
    }
}
