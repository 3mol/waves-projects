package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import cc.miaooo.waves.inventory.repository.InventoryCostSnapshotRepository
import jakarta.persistence.LockModeType
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaInventoryCostSnapshotRepositoryInner : JpaRepository<InventoryCostSnapshot, Long> {
    fun findByWarehouseCodeAndSkuCode(warehouseCode: String, skuCode: String): InventoryCostSnapshot?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM InventoryCostSnapshot s WHERE s.warehouseCode = :warehouseCode AND s.skuCode = :skuCode")
    fun findByWarehouseCodeAndSkuCodeForUpdate(
        @Param("warehouseCode") warehouseCode: String,
        @Param("skuCode") skuCode: String,
    ): InventoryCostSnapshot?

    @Query(
        """
        SELECT s FROM InventoryCostSnapshot s
        WHERE (:warehouseCode IS NULL OR s.warehouseCode = :warehouseCode)
          AND (:skuCode IS NULL OR s.skuCode = :skuCode)
        ORDER BY s.warehouseCode ASC, s.skuCode ASC
        """,
    )
    fun search(
        @Param("warehouseCode") warehouseCode: String?,
        @Param("skuCode") skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostSnapshot>
}

@Repository
@Profile("db")
class JpaInventoryCostSnapshotRepositoryAdapter(
    private val inner: JpaInventoryCostSnapshotRepositoryInner,
) : InventoryCostSnapshotRepository {

    override fun save(entity: InventoryCostSnapshot): InventoryCostSnapshot = inner.save(entity)
    override fun findById(id: Long): InventoryCostSnapshot? = inner.findById(id).orElse(null)
    override fun findAll(): List<InventoryCostSnapshot> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<InventoryCostSnapshot> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByWarehouseCodeAndSkuCode(warehouseCode: String, skuCode: String): InventoryCostSnapshot? =
        inner.findByWarehouseCodeAndSkuCode(warehouseCode, skuCode)

    override fun findByWarehouseCodeAndSkuCodeForUpdate(
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostSnapshot? =
        inner.findByWarehouseCodeAndSkuCodeForUpdate(warehouseCode, skuCode)

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostSnapshot> = inner.search(
        warehouseCode?.trim()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        pageable,
    )
}
