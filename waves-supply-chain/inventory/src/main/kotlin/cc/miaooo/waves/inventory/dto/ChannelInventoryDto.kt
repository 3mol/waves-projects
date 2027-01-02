package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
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
    val createdAt: LocalDateTime? = null,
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

data class SellableInventorySnapshotResponse(
    val id: Long?,
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableSource: SellableStockSource,
    val scopeKey: String,
    val baseQty: Int,
    val safetyStock: Int,
    val sellableQty: Int,
    val lastDispatchedQty: Int?,
    val reportVersion: Long,
    val lastCalculatedAt: LocalDateTime,
    val lastDispatchedAt: LocalDateTime?,
    val updatedAt: LocalDateTime?,
    val createdAt: LocalDateTime? = null,
)

data class SellableInventoryQueryResponse(
    val snapshots: PageResponse<SellableInventorySnapshotResponse>,
    val crossPoolWarnings: List<CrossPoolOverlapWarning>,
)

data class ChannelReconcileRequest(
    val skuCode: String? = null,
    val shopCode: String? = null,
    val forceReport: Boolean = false,
)

data class ChannelReconcileResponse(
    val triggeredSkus: Int,
    val recalculatedSkus: Int,
    val dispatchedReports: Int,
    val skippedReports: Int,
    val failedSkus: List<String>,
)
