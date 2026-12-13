package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.repository.ReceiveOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaReceiveOrderRepositoryInner : JpaRepository<ReceiveOrder, Long> {
    fun findByReceiveOrderCode(code: String): ReceiveOrder?
    fun existsByReceiveOrderCode(code: String): Boolean
    fun findByStatusIn(statuses: List<ReceiveOrderStatus>, pageable: Pageable): Page<ReceiveOrder>
    fun countByStatus(status: ReceiveOrderStatus): Long

    // JOIN FETCH 一次性带出明细，避免逐张收货单懒加载明细的 N+1 查询
    @Query(
        """
        SELECT DISTINCT r FROM ReceiveOrder r
        JOIN FETCH r.items i
        WHERE r.status = :status AND i.purchaseOrderCode IN :purchaseOrderCodes
        ORDER BY r.id ASC
        """,
    )
    fun findConfirmedWithItemsByPurchaseOrderCodes(
        @Param("status") status: ReceiveOrderStatus,
        @Param("purchaseOrderCodes") purchaseOrderCodes: Collection<String>,
    ): List<ReceiveOrder>
}

@Repository
@Profile("db")
class JpaReceiveOrderRepositoryAdapter(
    private val inner: JpaReceiveOrderRepositoryInner,
) : ReceiveOrderRepository {

    override fun save(entity: ReceiveOrder): ReceiveOrder = inner.save(entity)
    override fun findById(id: Long): ReceiveOrder? = inner.findById(id).orElse(null)
    override fun findAll(): List<ReceiveOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<ReceiveOrder> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByCode(code: String): ReceiveOrder? = inner.findByReceiveOrderCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByReceiveOrderCode(code)

    override fun findByStatusIn(
        statuses: List<ReceiveOrderStatus>,
        pageable: Pageable,
    ): Page<ReceiveOrder> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        return inner.findByStatusIn(statuses, pageable)
    }

    override fun countByStatus(status: ReceiveOrderStatus): Long = inner.countByStatus(status)

    override fun findConfirmedByPurchaseOrderCodes(purchaseOrderCodes: Collection<String>): List<ReceiveOrder> {
        // 空集合拼出的 IN () 不是合法 SQL，直接短路
        if (purchaseOrderCodes.isEmpty()) return emptyList()
        return inner.findConfirmedWithItemsByPurchaseOrderCodes(ReceiveOrderStatus.CONFIRMED, purchaseOrderCodes)
    }
}
