package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import java.math.BigDecimal

/**
 * 存货成本变动事件（`waves-inventory` 每落账一笔成本凭证后发布；当前为预留事件，暂无消费方）。
 * Topic = `InventoryCostChanged`，Key = `$warehouseCode:$skuCode`。
 */
class InventoryCostChanged(
    override val aggregateId: String,
    override val payload: InventoryCostChangedPayload,
) : DomainEvent<String, InventoryCostChangedPayload>()

data class InventoryCostChangedPayload(
    val warehouseCode: String,
    val skuCode: String,
    val ledgerCode: String,
    val ledgerSeq: Long,
    val entryType: CostLedgerEntryType,
    val onHandQtyAfter: Int,
    val totalCostBaseAfter: BigDecimal,
    val movingAvgUnitCostAfter: BigDecimal,
    val projectionEpoch: Long,
    val snapshotVersion: Long,
)
