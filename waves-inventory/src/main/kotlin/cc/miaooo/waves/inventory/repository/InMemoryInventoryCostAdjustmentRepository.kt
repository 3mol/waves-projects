package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.InventoryCostAdjustment
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInventoryCostAdjustmentRepository :
    InMemoryRepository<InventoryCostAdjustment>(),
    InventoryCostAdjustmentRepository {

    override fun findByAdjustmentCode(adjustmentCode: String): InventoryCostAdjustment? =
        store.values.find { it.adjustmentCode == adjustmentCode }

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        adjustmentType: CostAdjustmentType?,
        periodKey: String?,
        pageable: Pageable,
    ): Page<InventoryCostAdjustment> {
        val wh = warehouseCode?.trim()?.takeIf { it.isNotEmpty() }
        val sku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val period = periodKey?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { wh == null || it.warehouseCode == wh }
            .filter { sku == null || it.skuCode == sku }
            .filter { adjustmentType == null || it.adjustmentType == adjustmentType }
            .filter { period == null || it.periodKey == period }
            .sortedByDescending { it.id ?: 0L }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }
}
