package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

data class RedReversalRequest(
    val adjustmentCode: String? = null,
    @field:NotNull(message = "目标成本凭证 ID 不能为空")
    val targetLedgerId: Long,
    val reverseQty: Int? = null,
    val mode: CostAdjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
    val allocationStrategy: CostSnapshotAllocationStrategy = CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND,
    val originalBatchQty: Int? = null,
    val sourceDocType: String? = null,
    val sourceDocCode: String? = null,
    @field:NotBlank(message = "调整原因码不能为空")
    val reasonCode: String,
    @field:NotBlank(message = "调整原因明细不能为空")
    val reasonDetail: String,
    val dryRun: Boolean = false,
)

data class BlueCostAdjustmentRequest(
    val adjustmentCode: String? = null,
    @field:NotBlank(message = "仓库编码不能为空")
    val warehouseCode: String,
    @field:NotBlank(message = "SKU 编码不能为空")
    val skuCode: String,
    @field:NotNull(message = "调整类型不能为空")
    val adjustmentType: CostAdjustmentType,
    @field:NotNull(message = "调整金额不能为空")
    val deltaCostBase: BigDecimal,
    val mode: CostAdjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
    val allocationStrategy: CostSnapshotAllocationStrategy = CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND,
    val targetLedgerId: Long? = null,
    val originalBatchQty: Int? = null,
    val sourceDocType: String = "MANUAL_ADJUSTMENT",
    val sourceDocCode: String = "",
    @field:NotBlank(message = "调整原因码不能为空")
    val reasonCode: String,
    @field:NotBlank(message = "调整原因明细不能为空")
    val reasonDetail: String,
    val dryRun: Boolean = false,
)

data class RedReverseAndRepostRequest(
    val adjustmentCode: String? = null,
    @field:NotNull(message = "目标成本凭证 ID 不能为空")
    val targetLedgerId: Long,
    @field:NotNull(message = "蓝补/重录数量不能为空")
    val newQty: Int,
    @field:NotNull(message = "蓝补/重录本位币总成本不能为空")
    val newTotalCostBase: BigDecimal,
    val mode: CostAdjustmentMode = CostAdjustmentMode.RETROACTIVE_REPLAY,
    val sourceDocType: String? = null,
    val sourceDocCode: String? = null,
    @field:NotBlank(message = "调整原因码不能为空")
    val reasonCode: String,
    @field:NotBlank(message = "调整原因明细不能为空")
    val reasonDetail: String,
    val dryRun: Boolean = false,
)

data class ManualRevaluationRequest(
    val adjustmentCode: String? = null,
    @field:NotBlank(message = "仓库编码不能为空")
    val warehouseCode: String,
    @field:NotBlank(message = "SKU 编码不能为空")
    val skuCode: String,
    val targetUnitCost: BigDecimal? = null,
    val targetTotalCostBase: BigDecimal? = null,
    val sourceDocCode: String = "",
    @field:NotBlank(message = "调整原因码不能为空")
    val reasonCode: String,
    @field:NotBlank(message = "调整原因明细不能为空")
    val reasonDetail: String,
    val dryRun: Boolean = false,
)

data class RebuildProjectionRequest(
    @field:NotBlank(message = "仓库编码不能为空")
    val warehouseCode: String,
    @field:NotBlank(message = "SKU 编码不能为空")
    val skuCode: String,
    val reasonCode: String = "PROJECTION_REBUILD",
    val reasonDetail: String = "未关账期 CQRS 投影重放",
    val dryRun: Boolean = false,
)

data class CostSnapshotPreview(
    val onHandQty: Int,
    val totalCostBase: BigDecimal,
    val movingAvgUnitCost: BigDecimal,
    val snapshotVersion: Long,
    val projectionEpoch: Long,
)

data class CostAdjustmentExecutionResponse(
    val dryRun: Boolean,
    val adjustmentCode: String,
    val batchAdjustCode: String? = null,
    val warehouseCode: String,
    val skuCode: String,
    val adjustmentType: CostAdjustmentType,
    val adjustmentMode: CostAdjustmentMode,
    val allocationStrategy: CostSnapshotAllocationStrategy? = null,
    val deltaQty: Int,
    val deltaCostBase: BigDecimal,
    val absorbedCostBase: BigDecimal,
    val soldPortionVarianceBase: BigDecimal = BigDecimal.ZERO,
    val negativeFloorVarianceBase: BigDecimal = BigDecimal.ZERO,
    val zeroStockVarianceBase: BigDecimal = BigDecimal.ZERO,
    val retroactiveCogsAdjustmentBase: BigDecimal = BigDecimal.ZERO,
    val before: CostSnapshotPreview,
    val after: CostSnapshotPreview,
    val ledgerId: Long? = null,
    val repostLedgerId: Long? = null,
    val auditCode: String? = null,
    val newProjectionEpoch: Long? = null,
)

data class InventoryCostAdjustmentResponse(
    val id: Long?,
    val adjustmentCode: String,
    val warehouseCode: String,
    val skuCode: String,
    val adjustmentType: CostAdjustmentType,
    val adjustmentMode: CostAdjustmentMode,
    val allocationStrategy: CostSnapshotAllocationStrategy?,
    val sourceDocType: String,
    val sourceDocCode: String,
    val targetLedgerId: Long?,
    val batchAdjustCode: String?,
    val originalBatchQty: Int?,
    val deltaQty: Int,
    val deltaCostBase: BigDecimal,
    val absorbedCostBase: BigDecimal,
    val varianceCostBase: BigDecimal,
    val periodKey: String,
    val reasonCode: String,
    val reasonDetail: String,
    val operatorId: String,
    val auditCode: String,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime = createdAt,
)

data class ProjectionRebuildResponse(
    val dryRun: Boolean,
    val warehouseCode: String,
    val skuCode: String,
    val checkpointPeriodKey: String?,
    val checkpointLedgerSeq: Long,
    val replayedLedgerCount: Int,
    val previousEpoch: Long,
    val newEpoch: Long,
    val cogsDeltaBase: BigDecimal,
    val before: CostSnapshotPreview,
    val after: CostSnapshotPreview,
    val auditCode: String? = null,
)

data class CostAccountingPeriodResponse(
    val id: Long?,
    val periodKey: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val status: AccountingPeriodStatus,
    val closedBy: String?,
    val closedAt: LocalDateTime?,
    val snapshotCount: Int,
    val totalInventoryValueBase: BigDecimal,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class InventoryCostAuditLogResponse(
    val id: Long?,
    val auditCode: String,
    val warehouseCode: String,
    val skuCode: String,
    val actionType: String,
    val adjustmentCode: String?,
    val ledgerId: Long?,
    val sourceDocType: String,
    val sourceDocCode: String,
    val beforeSnapshotJson: String,
    val afterSnapshotJson: String,
    val deltaQty: Int,
    val deltaCostBase: BigDecimal,
    val varianceAmountBase: BigDecimal,
    val reasonCode: String,
    val reasonDetail: String,
    val operatorId: String,
    val operatorName: String?,
    val traceId: String?,
    val prevHash: String,
    val recordHash: String,
    val createdAt: LocalDateTime,
)

data class AuditChainVerificationResponse(
    val warehouseCode: String,
    val skuCode: String,
    val valid: Boolean,
    val recordCount: Int,
    val brokenAtAuditCode: String? = null,
    val expectedPrevHash: String? = null,
    val actualPrevHash: String? = null,
    val expectedRecordHash: String? = null,
    val actualRecordHash: String? = null,
)

data class PriceSnapshotDiffResponse(
    val warehouseCode: String,
    val skuCode: String,
    val fromEpoch: Long,
    val toEpoch: Long,
    val fromSnapshots: List<InventoryCostPriceSnapshotResponse>,
    val toSnapshots: List<InventoryCostPriceSnapshotResponse>,
    val fromFinalUnitCost: BigDecimal?,
    val toFinalUnitCost: BigDecimal?,
    val unitCostDiff: BigDecimal?,
    val fromFinalTotalCost: BigDecimal?,
    val toFinalTotalCost: BigDecimal?,
    val totalCostDiff: BigDecimal?,
)
