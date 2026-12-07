package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import java.time.LocalDateTime

data class WarehouseStockBreakdown(
    val warehouseCode: String,
    val warehouseName: String,
    val regionCode: String?,
    val availableQty: Int,
    val lockedQty: Int,
    val inTransitQty: Int,
    val unavailableQty: Int,
)

data class CentralInventoryResponse(
    val skuCode: String,
    val scopeKey: String,
    val centralAvailableQty: Int,
    val totalLockedQty: Int,
    val totalInTransitQty: Int,
    val totalUnavailableQty: Int,
    val warehouses: List<WarehouseStockBreakdown>,
)

data class LogicalInventoryResponse(
    val id: Long?,
    val shopCode: String,
    val skuCode: String,
    val scopeKey: String,
    val logicalMode: LogicalStockMode,
    val centralQty: Int,
    val allocatedQty: Int,
    val ratioNormalized: Boolean,
    val calcVersion: Long,
    val updatedAt: LocalDateTime?,
)

data class LogicalInventoryFlowResponse(
    val id: Long?,
    val shopCode: String,
    val skuCode: String,
    val scopeKey: String,
    val logicalMode: LogicalStockMode,
    val qtyBefore: Int,
    val qtyAfter: Int,
    val delta: Int,
    val centralQty: Int,
    val triggerReason: ChannelRecalcTriggerReason,
    val referenceCode: String?,
    val createdAt: LocalDateTime?,
)

data class CrossPoolOverlapWarning(
    val scopeKeyA: String,
    val shopCodesA: List<String>,
    val scopeKeyB: String,
    val shopCodesB: List<String>,
    val overlappingWarehouseCodes: List<String>,
)
