package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.purchase.entity.PurchaseCostCharge
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.purchase.repository.PurchaseCostChargeRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaPurchaseCostChargeRepositoryInner : JpaRepository<PurchaseCostCharge, Long> {
    fun findByChargeCode(code: String): PurchaseCostCharge?

    fun existsByChargeCode(code: String): Boolean

    fun countByStatus(status: PurchaseCostChargeStatus): Long

    // 可空过滤条件：参数为 null 时该条件短路（与 in-memory 实现的「null 即不过滤」语义一致）
    @Query(
        """
        SELECT c FROM PurchaseCostCharge c
        WHERE (:purchaseOrderCode IS NULL OR c.purchaseOrderCode = :purchaseOrderCode)
          AND (:status IS NULL OR c.status = :status)
        ORDER BY c.id DESC
        """,
    )
    fun search(
        @Param("purchaseOrderCode") purchaseOrderCode: String?,
        @Param("status") status: PurchaseCostChargeStatus?,
        pageable: Pageable,
    ): Page<PurchaseCostCharge>
}

@Repository
@Profile("db")
class JpaPurchaseCostChargeRepositoryAdapter(
    private val inner: JpaPurchaseCostChargeRepositoryInner,
) : PurchaseCostChargeRepository {

    override fun save(entity: PurchaseCostCharge): PurchaseCostCharge = inner.save(entity)
    override fun findById(id: Long): PurchaseCostCharge? = inner.findById(id).orElse(null)
    override fun findAll(): List<PurchaseCostCharge> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<PurchaseCostCharge> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): PurchaseCostCharge? = inner.findByChargeCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByChargeCode(code)

    override fun search(
        purchaseOrderCode: String?,
        status: PurchaseCostChargeStatus?,
        pageable: Pageable,
    ): Page<PurchaseCostCharge> = inner.search(purchaseOrderCode, status, pageable)

    override fun countByStatus(status: PurchaseCostChargeStatus): Long = inner.countByStatus(status)
}
