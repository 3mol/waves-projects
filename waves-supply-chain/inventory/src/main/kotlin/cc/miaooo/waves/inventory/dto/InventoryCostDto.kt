package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import java.math.BigDecimal
import java.time.LocalDateTime

data class InventoryCostSnapshotResponse(
    val id: Long?,
    val warehouseCode: String,
    val skuCode: String,
    val onHandQty: Int,
    val totalCostBase: BigDecimal,
    val movingAvgUnitCost: BigDecimal,
    val lastLedgerSeq: Long,
    val snapshotVersion: Long,
    val projectionEpoch: Long,
    val lastCostChangeAt: LocalDateTime?,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class InventoryCostLedgerResponse(
    val id: Long?,
    val ledgerCode: String,
    val warehouseCode: String,
    val skuCode: String,
    val ledgerSeq: Long,
    val periodKey: String,
    val idempotencyKey: String,
    val entryType: CostLedgerEntryType,
    val sourceDocType: String,
    val sourceDocCode: String,
    val reversalOfLedgerId: Long?,
    val effectiveTargetSeq: Long?,
    val batchAdjustCode: String?,
    val qtyDelta: Int,
    val costDeltaBase: BigDecimal,
    val unitCostApplied: BigDecimal,
    val currencyCode: String,
    val exchangeRate: BigDecimal,
    val originalAmount: BigDecimal?,
    val occurredAt: LocalDateTime,
    val createdBy: String,
)

data class CostVarianceEntryResponse(
    val id: Long?,
    val varianceCode: String,
    val warehouseCode: String,
    val skuCode: String,
    val periodKey: String,
    val varianceType: CostVarianceType,
    val amountBase: BigDecimal,
    val sourceDocType: String,
    val sourceDocCode: String,
    val ledgerId: Long?,
    val adjustmentCode: String?,
    val remark: String?,
    val createdAt: LocalDateTime,
)

data class TransferInTransitCostResponse(
    val id: Long?,
    val shipmentCode: String,
    val transferOrderCode: String,
    val fromWarehouseCode: String,
    val toWarehouseCode: String,
    val skuCode: String,
    val quantity: Int,
    val goodsCostBase: BigDecimal,
    val allocatedFreightBase: BigDecimal,
    val status: TransferTransitCostStatus,
    val outboundOrderCode: String?,
    val inboundOrderCode: String?,
    val capitalizedAt: LocalDateTime?,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class InventoryCostPriceSnapshotResponse(
    val id: Long?,
    val warehouseCode: String,
    val skuCode: String,
    val projectionEpoch: Long,
    val snapshotVersion: Long,
    val ledgerSeq: Long,
    val ledgerId: Long,
    val effectiveAt: LocalDateTime,
    val changeType: String,
    val qtyBefore: Int,
    val qtyAfter: Int,
    val totalCostBefore: BigDecimal,
    val totalCostAfter: BigDecimal,
    val unitCostBefore: BigDecimal,
    val unitCostAfter: BigDecimal,
    val isActive: Boolean,
    val supersededByEpoch: Long?,
    val adjustmentCode: String?,
    val auditCode: String,
)
