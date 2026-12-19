package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface InventoryCostSnapshotRepository : Repository<InventoryCostSnapshot, Long> {
    fun findByWarehouseCodeAndSkuCode(warehouseCode: String, skuCode: String): InventoryCostSnapshot?
    fun findByWarehouseCodeAndSkuCodeForUpdate(warehouseCode: String, skuCode: String): InventoryCostSnapshot?
    fun search(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostSnapshot>
}
