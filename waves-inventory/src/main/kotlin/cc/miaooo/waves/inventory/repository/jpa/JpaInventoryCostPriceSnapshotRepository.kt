package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import cc.miaooo.waves.inventory.repository.InventoryCostPriceSnapshotRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

interface JpaInventoryCostPriceSnapshotRepositoryInner : JpaRepository<InventoryCostPriceSnapshot, Long> {
    @Query(
        """
        SELECT p FROM InventoryCostPriceSnapshot p
        WHERE (:warehouseCode IS NULL OR p.warehouseCode = :warehouseCode)
          AND (:skuCode IS NULL OR p.skuCode = :skuCode)
          AND (:projectionEpoch IS NULL OR p.projectionEpoch = :projectionEpoch)
          AND (:activeOnly = FALSE OR p.isActive = TRUE)
        ORDER BY p.projectionEpoch DESC, p.snapshotVersion DESC
        """,
    )
    fun search(
        @Param("warehouseCode") warehouseCode: String?,
        @Param("skuCode") skuCode: String?,
        @Param("projectionEpoch") projectionEpoch: Long?,
        @Param("activeOnly") activeOnly: Boolean,
        pageable: Pageable,
    ): Page<InventoryCostPriceSnapshot>

    fun findByWarehouseCodeAndSkuCodeAndIsActiveTrueOrderBySnapshotVersionAsc(
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostPriceSnapshot>

    fun findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc(
        warehouseCode: String,
        skuCode: String,
        projectionEpoch: Long,
    ): List<InventoryCostPriceSnapshot>

    fun findFirstByWarehouseCodeAndSkuCodeAndIsActiveTrueAndEffectiveAtLessThanEqualOrderByEffectiveAtDescSnapshotVersionDesc(
        warehouseCode: String,
        skuCode: String,
        asOf: LocalDateTime,
    ): InventoryCostPriceSnapshot?

    @Modifying
    @Query(
        """
        UPDATE InventoryCostPriceSnapshot p
        SET p.isActive = FALSE, p.supersededByEpoch = :supersededByEpoch
        WHERE p.warehouseCode = :warehouseCode AND p.skuCode = :skuCode AND p.isActive = TRUE
        """,
    )
    fun markActiveSuperseded(
        @Param("warehouseCode") warehouseCode: String,
        @Param("skuCode") skuCode: String,
        @Param("supersededByEpoch") supersededByEpoch: Long,
    ): Int
}

@Repository
@Profile("db")
class JpaInventoryCostPriceSnapshotRepositoryAdapter(
    private val inner: JpaInventoryCostPriceSnapshotRepositoryInner,
) : InventoryCostPriceSnapshotRepository {

    override fun save(entity: InventoryCostPriceSnapshot): InventoryCostPriceSnapshot = inner.save(entity)
    override fun findById(id: Long): InventoryCostPriceSnapshot? = inner.findById(id).orElse(null)
    override fun findAll(): List<InventoryCostPriceSnapshot> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<InventoryCostPriceSnapshot> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        projectionEpoch: Long?,
        activeOnly: Boolean,
        pageable: Pageable,
    ): Page<InventoryCostPriceSnapshot> = inner.search(
        warehouseCode?.trim()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        projectionEpoch,
        activeOnly,
        pageable,
    )

    override fun listActiveByWarehouseAndSku(
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostPriceSnapshot> =
        inner.findByWarehouseCodeAndSkuCodeAndIsActiveTrueOrderBySnapshotVersionAsc(warehouseCode, skuCode)

    override fun findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc(
        warehouseCode: String,
        skuCode: String,
        projectionEpoch: Long,
    ): List<InventoryCostPriceSnapshot> =
        inner.findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc(
            warehouseCode,
            skuCode,
            projectionEpoch,
        )

    override fun findActiveAsOf(
        warehouseCode: String,
        skuCode: String,
        asOf: LocalDateTime,
    ): InventoryCostPriceSnapshot? =
        inner.findFirstByWarehouseCodeAndSkuCodeAndIsActiveTrueAndEffectiveAtLessThanEqualOrderByEffectiveAtDescSnapshotVersionDesc(
            warehouseCode,
            skuCode,
            asOf,
        )

    override fun markActiveSuperseded(
        warehouseCode: String,
        skuCode: String,
        supersededByEpoch: Long,
    ): Int = inner.markActiveSuperseded(warehouseCode, skuCode, supersededByEpoch)
}
