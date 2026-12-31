package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInventoryCostSnapshotRepository :
    InMemoryRepository<InventoryCostSnapshot>(),
    InventoryCostSnapshotRepository {

    override fun findByWarehouseCodeAndSkuCode(warehouseCode: String, skuCode: String): InventoryCostSnapshot? =
        store.values.find { it.warehouseCode == warehouseCode && it.skuCode == skuCode }

    override fun findByWarehouseCodeAndSkuCodeForUpdate(
        warehouseCode: String,
        skuCode: String,
    ): InventoryCostSnapshot? = findByWarehouseCodeAndSkuCode(warehouseCode, skuCode)

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostSnapshot> {
        val wh = warehouseCode?.trim()?.takeIf { it.isNotEmpty() }
        val sku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { wh == null || it.warehouseCode == wh }
            .filter { sku == null || it.skuCode == sku }
            .sortedWith(compareBy({ it.warehouseCode }, { it.skuCode }))
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }
}
