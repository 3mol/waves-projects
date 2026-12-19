package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import java.time.LocalDateTime

interface InventoryCostPriceSnapshotRepository : Repository<InventoryCostPriceSnapshot, Long> {
    fun search(
        warehouseCode: String?,
        skuCode: String?,
        projectionEpoch: Long?,
        activeOnly: Boolean,
        pageable: Pageable,
    ): Page<InventoryCostPriceSnapshot>

    fun listActiveByWarehouseAndSku(warehouseCode: String, skuCode: String): List<InventoryCostPriceSnapshot>

    fun findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc(
        warehouseCode: String,
        skuCode: String,
        projectionEpoch: Long,
    ): List<InventoryCostPriceSnapshot>

    fun findActiveAsOf(
        warehouseCode: String,
        skuCode: String,
        asOf: LocalDateTime,
    ): InventoryCostPriceSnapshot?

    fun markActiveSuperseded(
        warehouseCode: String,
        skuCode: String,
        supersededByEpoch: Long,
    ): Int
}
