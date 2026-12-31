package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.inventory.dto.CentralInventoryResponse
import cc.miaooo.waves.inventory.dto.WarehouseStockBreakdown
import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.entity.Warehouse
import cc.miaooo.waves.inventory.repository.InventoryRepository
import cc.miaooo.waves.inventory.repository.WarehouseRepository
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class CentralInventoryService(
    private val inventoryRepository: InventoryRepository,
    private val warehouseRepository: WarehouseRepository,
    private val warehouseScopeResolver: WarehouseScopeResolver,
) {

    fun computeCentralQty(
        skuCode: String,
        warehouses: List<Warehouse>,
        inventories: List<Inventory>,
    ): Int {
        val enabledWarehouseCodes = warehouses
            .asSequence()
            .filter { it.status == 1 }
            .map { it.code }
            .toSet()
        if (enabledWarehouseCodes.isEmpty()) return 0
        return inventories
            .asSequence()
            .filter { it.skuCode == skuCode && it.warehouseCode in enabledWarehouseCodes }
            .sumOf { maxOf(0, it.availableQty) }
    }

    fun queryCentralInventory(
        skuCode: String?,
        warehouseRegions: List<String> = emptyList(),
        warehouseCodes: List<String> = emptyList(),
        pageable: Pageable,
    ): PageResponse<CentralInventoryResponse> {
        val allWarehouses = warehouseRepository.findAll()
        val scope = warehouseScopeResolver.resolveScope(warehouseCodes, warehouseRegions, allWarehouses)
        val warehouseByCode = scope.warehouses.associateBy { it.code }
        val normalizedSku = skuCode?.trim()?.takeIf { it.isNotEmpty() }

        val rawInventories = if (normalizedSku != null) {
            inventoryRepository.listBySku(normalizedSku)
        } else {
            inventoryRepository.findAll()
        }

        val aggregated = rawInventories
            .filter { it.warehouseCode in warehouseByCode }
            .groupBy { it.skuCode }
            .entries
            .sortedBy { it.key }
            .map { (sku, items) ->
                val breakdowns = items
                    .sortedBy { it.warehouseCode }
                    .map { inv ->
                        val wh = warehouseByCode.getValue(inv.warehouseCode)
                        WarehouseStockBreakdown(
                            warehouseCode = wh.code,
                            warehouseName = wh.name,
                            regionCode = wh.regionCode,
                            availableQty = maxOf(0, inv.availableQty),
                            lockedQty = maxOf(0, inv.lockedQty),
                            inTransitQty = maxOf(0, inv.inTransitQty),
                            unavailableQty = maxOf(0, inv.unavailableQty),
                        )
                    }
                CentralInventoryResponse(
                    skuCode = sku,
                    scopeKey = scope.scopeKey,
                    centralAvailableQty = breakdowns.sumOf { it.availableQty },
                    totalLockedQty = breakdowns.sumOf { it.lockedQty },
                    totalInTransitQty = breakdowns.sumOf { it.inTransitQty },
                    totalUnavailableQty = breakdowns.sumOf { it.unavailableQty },
                    warehouses = breakdowns,
                )
            }

        val from = pageable.offset.toInt().coerceAtMost(aggregated.size)
        val to = (from + pageable.pageSize).coerceAtMost(aggregated.size)
        val slice = if (from >= to) emptyList() else aggregated.subList(from, to)
        return PageImpl(slice, pageable, aggregated.size.toLong()).toResponse { it }
    }
}
