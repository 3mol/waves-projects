package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustment
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import cc.miaooo.waves.purchase.repository.PurchasePriceAdjustmentRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaPurchasePriceAdjustmentRepositoryInner : JpaRepository<PurchasePriceAdjustment, Long> {
    fun findByAdjustmentCode(code: String): PurchasePriceAdjustment?

    fun existsByAdjustmentCode(code: String): Boolean

    fun countByStatus(status: PurchasePriceAdjustmentStatus): Long

    // 可空过滤条件：参数为 null 时该条件短路（与 in-memory 实现的「null 即不过滤」语义一致）
    @Query(
        """
        SELECT a FROM PurchasePriceAdjustment a
        WHERE (:purchaseOrderCode IS NULL OR a.purchaseOrderCode = :purchaseOrderCode)
          AND (:receiveOrderCode IS NULL OR a.receiveOrderCode = :receiveOrderCode)
          AND (:status IS NULL OR a.status = :status)
        ORDER BY a.id DESC
        """,
    )
    fun search(
        @Param("purchaseOrderCode") purchaseOrderCode: String?,
        @Param("receiveOrderCode") receiveOrderCode: String?,
        @Param("status") status: PurchasePriceAdjustmentStatus?,
        pageable: Pageable,
    ): Page<PurchasePriceAdjustment>
}

@Repository
@Profile("db")
class JpaPurchasePriceAdjustmentRepositoryAdapter(
    private val inner: JpaPurchasePriceAdjustmentRepositoryInner,
) : PurchasePriceAdjustmentRepository {

    override fun save(entity: PurchasePriceAdjustment): PurchasePriceAdjustment = inner.save(entity)
    override fun findById(id: Long): PurchasePriceAdjustment? = inner.findById(id).orElse(null)
    override fun findAll(): List<PurchasePriceAdjustment> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<PurchasePriceAdjustment> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): PurchasePriceAdjustment? = inner.findByAdjustmentCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByAdjustmentCode(code)

    override fun search(
        purchaseOrderCode: String?,
        receiveOrderCode: String?,
        status: PurchasePriceAdjustmentStatus?,
        pageable: Pageable,
    ): Page<PurchasePriceAdjustment> = inner.search(purchaseOrderCode, receiveOrderCode, status, pageable)

    override fun countByStatus(status: PurchasePriceAdjustmentStatus): Long = inner.countByStatus(status)
}
