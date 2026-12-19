package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.InventoryCostAdjustment
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface InventoryCostAdjustmentRepository : Repository<InventoryCostAdjustment, Long> {
    fun findByAdjustmentCode(adjustmentCode: String): InventoryCostAdjustment?
    fun search(
        warehouseCode: String?,
        skuCode: String?,
        adjustmentType: CostAdjustmentType?,
        periodKey: String?,
        pageable: Pageable,
    ): Page<InventoryCostAdjustment>
}
