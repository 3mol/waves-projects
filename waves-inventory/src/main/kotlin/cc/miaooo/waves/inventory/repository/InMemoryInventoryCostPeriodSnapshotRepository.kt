package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.InventoryCostPeriodSnapshot
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInventoryCostPeriodSnapshotRepository :
    InMemoryRepository<InventoryCostPeriodSnapshot>(),
    InventoryCostPeriodSnapshotRepository {

    override fun findByPeriodKeyAndWarehouseCodeAndSkuCode(
        periodKey: String,
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot? =
        store.values.find {
            it.periodKey == periodKey && it.warehouseCode == warehouseCode && it.skuCode == skuCode
        }

    override fun findLatestForWarehouseAndSku(
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot? =
        store.values
            .filter { it.warehouseCode == warehouseCode && it.skuCode == skuCode }
            .maxByOrNull { it.periodKey }

    override fun findByPeriodKey(periodKey: String): List<InventoryCostPeriodSnapshot> =
        store.values
            .filter { it.periodKey == periodKey }
            .sortedWith(compareBy({ it.warehouseCode }, { it.skuCode }))
}
