package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.inventory.entity.InventoryCostAdjustment
import cc.miaooo.waves.inventory.repository.InventoryCostAdjustmentRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaInventoryCostAdjustmentRepositoryInner : JpaRepository<InventoryCostAdjustment, Long> {
    fun findByAdjustmentCode(adjustmentCode: String): InventoryCostAdjustment?

    @Query(
        """
        SELECT a FROM InventoryCostAdjustment a
        WHERE (:warehouseCode IS NULL OR a.warehouseCode = :warehouseCode)
          AND (:skuCode IS NULL OR a.skuCode = :skuCode)
          AND (:adjustmentType IS NULL OR a.adjustmentType = :adjustmentType)
          AND (:periodKey IS NULL OR a.periodKey = :periodKey)
        ORDER BY a.id DESC
        """,
    )
    fun search(
        @Param("warehouseCode") warehouseCode: String?,
        @Param("skuCode") skuCode: String?,
        @Param("adjustmentType") adjustmentType: CostAdjustmentType?,
        @Param("periodKey") periodKey: String?,
        pageable: Pageable,
    ): Page<InventoryCostAdjustment>
}

@Repository
@Profile("db")
class JpaInventoryCostAdjustmentRepositoryAdapter(
    private val inner: JpaInventoryCostAdjustmentRepositoryInner,
) : InventoryCostAdjustmentRepository {

    override fun save(entity: InventoryCostAdjustment): InventoryCostAdjustment = inner.save(entity)
    override fun findById(id: Long): InventoryCostAdjustment? = inner.findById(id).orElse(null)
    override fun findAll(): List<InventoryCostAdjustment> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<InventoryCostAdjustment> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByAdjustmentCode(adjustmentCode: String): InventoryCostAdjustment? =
        inner.findByAdjustmentCode(adjustmentCode)

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        adjustmentType: CostAdjustmentType?,
        periodKey: String?,
        pageable: Pageable,
    ): Page<InventoryCostAdjustment> = inner.search(
        warehouseCode?.trim()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        adjustmentType,
        periodKey?.trim()?.takeIf { it.isNotEmpty() },
        pageable,
    )
}
