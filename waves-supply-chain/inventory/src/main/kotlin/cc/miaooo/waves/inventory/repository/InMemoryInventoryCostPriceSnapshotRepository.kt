package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

@Repository
@Profile("in-memory")
class InMemoryInventoryCostPriceSnapshotRepository :
    InMemoryRepository<InventoryCostPriceSnapshot>(),
    InventoryCostPriceSnapshotRepository {

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        projectionEpoch: Long?,
        activeOnly: Boolean,
        pageable: Pageable,
    ): Page<InventoryCostPriceSnapshot> {
        val wh = warehouseCode?.trim()?.takeIf { it.isNotEmpty() }
        val sku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { wh == null || it.warehouseCode == wh }
            .filter { sku == null || it.skuCode == sku }
            .filter { projectionEpoch == null || it.projectionEpoch == projectionEpoch }
            .filter { !activeOnly || it.isActive }
            .sortedWith(
                compareByDescending<InventoryCostPriceSnapshot> { it.projectionEpoch }
                    .thenByDescending { it.snapshotVersion },
            )
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }

    override fun listActiveByWarehouseAndSku(
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostPriceSnapshot> =
        store.values
            .filter { it.warehouseCode == warehouseCode && it.skuCode == skuCode && it.isActive }
            .sortedBy { it.snapshotVersion }

    override fun findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc(
        warehouseCode: String,
        skuCode: String,
        projectionEpoch: Long,
    ): List<InventoryCostPriceSnapshot> =
        store.values
            .filter {
                it.warehouseCode == warehouseCode &&
                    it.skuCode == skuCode &&
                    it.projectionEpoch == projectionEpoch
            }
            .sortedBy { it.snapshotVersion }

    override fun findActiveAsOf(
        warehouseCode: String,
        skuCode: String,
        asOf: LocalDateTime,
    ): InventoryCostPriceSnapshot? =
        store.values
            .filter {
                it.warehouseCode == warehouseCode &&
                    it.skuCode == skuCode &&
                    it.isActive &&
                    !it.effectiveAt.isAfter(asOf)
            }
            .maxWithOrNull(compareBy<InventoryCostPriceSnapshot> { it.effectiveAt }.thenBy { it.snapshotVersion })

    override fun markActiveSuperseded(
        warehouseCode: String,
        skuCode: String,
        supersededByEpoch: Long,
    ): Int {
        var count = 0
        store.values
            .filter { it.warehouseCode == warehouseCode && it.skuCode == skuCode && it.isActive }
            .forEach {
                it.isActive = false
                it.supersededByEpoch = supersededByEpoch
                count++
            }
        return count
    }
}
