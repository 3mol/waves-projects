package cc.miaooo.waves.stats.translator

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.stats.fact.CostMovementCategory
import cc.miaooo.waves.stats.fact.CostMovementFact
import cc.miaooo.waves.stats.fact.InventorySnapshotAfter
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.requireNonBlank
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.requireNonNegative
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleAmount
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleUnitCost
import org.springframework.stereotype.Component

/**
 * 存货成本域 ACL 纯函数翻译器。
 *
 * 显式约束：`waves-stats` 不消费 `PurchaseCostAdjusted`（采购价差调账经 `waves-inventory` 落账后
 * 会统一发出 `InventoryCostChanged`），以彻底避免 COGS 或成本调账双计。
 */
@Component
class InventoryCostStatsTranslator {

    fun translateInventoryCostChanged(event: InventoryCostChanged): CostMovementFact {
        val eventId = requireNonBlank(event.eventId, "eventId")
        val payload = event.payload
        val warehouseCode = requireNonBlank(payload.warehouseCode, "warehouseCode")
        val skuCode = requireNonBlank(payload.skuCode, "skuCode")
        val ledgerCode = requireNonBlank(payload.ledgerCode, "ledgerCode")
        val ledgerSeq = requireNonNegative(payload.ledgerSeq, "ledgerSeq")

        val category = classifyEntryType(payload.entryType)
        val snapshotAfter = InventorySnapshotAfter(
            onHandQty = payload.onHandQtyAfter,
            totalCostBase = scaleAmount(payload.totalCostBaseAfter),
            movingAvgUnitCost = scaleUnitCost(payload.movingAvgUnitCostAfter),
            ledgerSeq = ledgerSeq,
            projectionEpoch = payload.projectionEpoch,
            snapshotVersion = payload.snapshotVersion,
        )

        return CostMovementFact(
            eventId = eventId,
            sourceTopic = TOPIC_INVENTORY_COST_CHANGED,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            ledgerCode = ledgerCode,
            ledgerSeq = ledgerSeq,
            entryType = payload.entryType.name,
            category = category,
            qtyDelta = payload.qtyDelta,
            costDeltaBase = scaleAmount(payload.costDeltaBase),
            snapshotAfter = snapshotAfter,
        )
    }

    private fun classifyEntryType(entryType: CostLedgerEntryType): CostMovementCategory = when (entryType) {
        CostLedgerEntryType.SALES_OUTBOUND -> CostMovementCategory.COGS
        CostLedgerEntryType.PURCHASE_INBOUND -> CostMovementCategory.PURCHASE_IN
        CostLedgerEntryType.PURCHASE_RETURN_OUT -> CostMovementCategory.RETURN_OUT
        CostLedgerEntryType.RED_REVERSAL,
        CostLedgerEntryType.BLUE_DEDUCTION,
        CostLedgerEntryType.BLUE_SUPPLEMENT,
        CostLedgerEntryType.MANUAL_REVALUATION,
        -> CostMovementCategory.ADJUSTMENT
        CostLedgerEntryType.TRANSFER_OUT,
        CostLedgerEntryType.TRANSFER_IN,
        CostLedgerEntryType.RETURN_INBOUND,
        CostLedgerEntryType.STOCK_ADJUST_IN,
        CostLedgerEntryType.STOCK_ADJUST_OUT,
        -> CostMovementCategory.OTHER
    }

    companion object {
        const val TOPIC_INVENTORY_COST_CHANGED = "InventoryCostChanged"
    }
}
