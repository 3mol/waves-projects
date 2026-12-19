package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.InventoryCostPeriodSnapshot

interface InventoryCostPeriodSnapshotRepository : Repository<InventoryCostPeriodSnapshot, Long> {
    fun findByPeriodKeyAndWarehouseCodeAndSkuCode(
        periodKey: String,
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot?

    fun findLatestForWarehouseAndSku(
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostPeriodSnapshot?

    fun findByPeriodKey(periodKey: String): List<InventoryCostPeriodSnapshot>
}
