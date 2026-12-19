package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.InventoryCostPeriodSnapshot
import cc.miaooo.waves.inventory.repository.InventoryCostPeriodSnapshotRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaInventoryCostPeriodSnapshotRepositoryInner : JpaRepository<InventoryCostPeriodSnapshot, Long> {
    fun findByPeriodKeyAndWarehouseCodeAndSkuCode(
        periodKey: String,
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot?

    fun findFirstByWarehouseCodeAndSkuCodeOrderByPeriodKeyDesc(
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot?

    fun findByPeriodKeyOrderByWarehouseCodeAscSkuCodeAsc(periodKey: String): List<InventoryCostPeriodSnapshot>
}

@Repository
@Profile("db")
class JpaInventoryCostPeriodSnapshotRepositoryAdapter(
    private val inner: JpaInventoryCostPeriodSnapshotRepositoryInner,
) : InventoryCostPeriodSnapshotRepository {

    override fun save(entity: InventoryCostPeriodSnapshot): InventoryCostPeriodSnapshot = inner.save(entity)
    override fun findById(id: Long): InventoryCostPeriodSnapshot? = inner.findById(id).orElse(null)
    override fun findAll(): List<InventoryCostPeriodSnapshot> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<InventoryCostPeriodSnapshot> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByPeriodKeyAndWarehouseCodeAndSkuCode(
        periodKey: String,
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot? =
        inner.findByPeriodKeyAndWarehouseCodeAndSkuCode(periodKey, warehouseCode, skuCode)

    override fun findLatestForWarehouseAndSku(
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot? =
        inner.findFirstByWarehouseCodeAndSkuCodeOrderByPeriodKeyDesc(warehouseCode, skuCode)

    override fun findByPeriodKey(periodKey: String): List<InventoryCostPeriodSnapshot> =
        inner.findByPeriodKeyOrderByWarehouseCodeAscSkuCodeAsc(periodKey)
}
