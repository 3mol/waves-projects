package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import java.math.BigDecimal

/**
 * 采购成本调账事件（`waves-purchase` 经 Outbox 发布，`waves-inventory` 消费后驱动存货红冲蓝减）。
 * Topic = `PurchaseCostAdjusted`，Key = `$warehouseCode:$skuCode`（同一仓同一 SKU 串行消费）。
 */
class PurchaseCostAdjusted(
    override val aggregateId: String,
    override val payload: PurchaseCostAdjustedPayload,
) : DomainEvent<String, PurchaseCostAdjustedPayload>()

data class PurchaseCostAdjustedPayload(
    val adjustmentCode: String,
    val purchaseOrderCode: String,
    val receiveOrderCode: String,
    val sourceInboundCode: String,
    val warehouseCode: String,
    val skuCode: String,
    val adjustmentType: CostAdjustmentType,
    val snapshotMode: CostAdjustmentMode,
    val originalBatchQty: Int,
    val deltaQty: Int,
    val deltaCostBase: BigDecimal,
    val reasonCode: String,
    val reasonDetail: String,
    val operatorId: String,
)
