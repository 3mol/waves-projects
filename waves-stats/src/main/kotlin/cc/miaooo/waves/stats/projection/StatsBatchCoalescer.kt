package cc.miaooo.waves.stats.projection

import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.fact.CostMovementCategory
import cc.miaooo.waves.stats.fact.CostMovementFact
import cc.miaooo.waves.stats.fact.FreightExpenseFact
import cc.miaooo.waves.stats.fact.FulfillmentMilestoneFact
import cc.miaooo.waves.stats.fact.FulfillmentMilestoneType
import cc.miaooo.waves.stats.fact.InventorySnapshotAfter
import cc.miaooo.waves.stats.fact.ProcurementFact
import cc.miaooo.waves.stats.fact.ProcurementFactType
import cc.miaooo.waves.stats.fact.RevenueRecognizedFact
import cc.miaooo.waves.stats.fact.SalesOrderFact
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleAmount
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleUnitCost
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

data class ShopSalesKey(
    val statDate: LocalDate,
    val salesPlatform: String,
    val shopCode: String,
)

data class SkuSalesKey(
    val statDate: LocalDate,
    val dimensionType: SkuDimensionType,
    val skuKey: String,
)

data class WarehouseSkuKey(
    val warehouseCode: String,
    val skuCode: String,
)

data class OverviewDelta(
    var orderCount: Int = 0,
    var orderUnits: Int = 0,
    var gmvEstimateBase: BigDecimal = zeroAmount(),
    var receivableBase: BigDecimal = zeroAmount(),
    var cogsBase: BigDecimal = zeroAmount(),
    var freightBase: BigDecimal = zeroAmount(),
    var purchaseInBase: BigDecimal = zeroAmount(),
    var purchaseReturnBase: BigDecimal = zeroAmount(),
    var extraCostBase: BigDecimal = zeroAmount(),
    var priceAdjustBase: BigDecimal = zeroAmount(),
    var costAdjustBase: BigDecimal = zeroAmount(),
    var shipmentsCompletedCount: Int = 0,
    var transfersCompletedCount: Int = 0,
    var transferItemsQty: Int = 0,
)

data class ShopSalesDelta(
    var orderCount: Int = 0,
    var orderUnits: Int = 0,
    var gmvEstimateBase: BigDecimal = zeroAmount(),
)

data class SkuSalesDelta(
    var salesQty: Int = 0,
    var revenueBase: BigDecimal = zeroAmount(),
    var cogsBase: BigDecimal = zeroAmount(),
    var adjustBase: BigDecimal = zeroAmount(),
)

data class InventorySnapshotCandidate(
    val warehouseCode: String,
    val skuCode: String,
    val onHandQty: Int,
    val totalCostBase: BigDecimal,
    val movingAvgUnitCost: BigDecimal,
    val lastLedgerSeq: Long,
    val projectionEpoch: Long,
    val snapshotVersion: Long,
    val lastEventAt: LocalDateTime,
)

data class CoalescedStatsDelta(
    val overviewDeltas: Map<LocalDate, OverviewDelta>,
    val shopSalesDeltas: Map<ShopSalesKey, ShopSalesDelta>,
    val skuSalesDeltas: Map<SkuSalesKey, SkuSalesDelta>,
    val inventorySnapshots: Map<WarehouseSkuKey, InventorySnapshotCandidate>,
)

private fun zeroAmount(): BigDecimal = scaleAmount(BigDecimal.ZERO)

/**
 * 纯内存微批合并器（零副作用、全程 `BigDecimal` 精确计算）：
 * 将同一批次内的多条标准统计事实按目标宽表主键预先归并，
 * 使每个主键在同一事务内至多执行 1 次 UPSERT，显著降低热点行更新频率。
 */
object StatsBatchCoalescer {

    fun coalesce(facts: List<StatsFactEvent>): CoalescedStatsDelta {
        val overviewMap = linkedMapOf<LocalDate, OverviewDelta>()
        val shopMap = linkedMapOf<ShopSalesKey, ShopSalesDelta>()
        val skuMap = linkedMapOf<SkuSalesKey, SkuSalesDelta>()
        val snapshotMap = linkedMapOf<WarehouseSkuKey, InventorySnapshotCandidate>()

        for (fact in facts) {
            when (fact) {
                is SalesOrderFact -> applySalesOrder(fact, overviewMap, shopMap, skuMap)
                is RevenueRecognizedFact -> {
                    val ov = overviewMap.getOrPut(fact.statDate) { OverviewDelta() }
                    ov.receivableBase = scaleAmount(ov.receivableBase.add(fact.amountBase))
                }
                is CostMovementFact -> applyCostMovement(fact, overviewMap, skuMap, snapshotMap)
                is ProcurementFact -> applyProcurement(fact, overviewMap)
                is FreightExpenseFact -> {
                    val ov = overviewMap.getOrPut(fact.statDate) { OverviewDelta() }
                    ov.freightBase = scaleAmount(ov.freightBase.add(fact.amountBase))
                }
                is FulfillmentMilestoneFact -> applyFulfillmentMilestone(fact, overviewMap)
            }
        }

        return CoalescedStatsDelta(
            overviewDeltas = overviewMap,
            shopSalesDeltas = shopMap,
            skuSalesDeltas = skuMap,
            inventorySnapshots = snapshotMap,
        )
    }

    private fun applySalesOrder(
        fact: SalesOrderFact,
        overviewMap: MutableMap<LocalDate, OverviewDelta>,
        shopMap: MutableMap<ShopSalesKey, ShopSalesDelta>,
        skuMap: MutableMap<SkuSalesKey, SkuSalesDelta>,
    ) {
        val totalUnits = fact.items.sumOf { it.quantity }
        val totalGmv = fact.items.fold(zeroAmount()) { acc, item ->
            scaleAmount(acc.add(item.amountBase))
        }

        val ov = overviewMap.getOrPut(fact.statDate) { OverviewDelta() }
        ov.orderCount += fact.orderCount
        ov.orderUnits += totalUnits
        ov.gmvEstimateBase = scaleAmount(ov.gmvEstimateBase.add(totalGmv))

        val shopKey = ShopSalesKey(fact.statDate, fact.salesPlatform, fact.shopCode)
        val shop = shopMap.getOrPut(shopKey) { ShopSalesDelta() }
        shop.orderCount += fact.orderCount
        shop.orderUnits += totalUnits
        shop.gmvEstimateBase = scaleAmount(shop.gmvEstimateBase.add(totalGmv))

        for (item in fact.items) {
            val skuKey = SkuSalesKey(fact.statDate, SkuDimensionType.PLATFORM_SKU, item.platformSku)
            val sku = skuMap.getOrPut(skuKey) { SkuSalesDelta() }
            sku.salesQty += item.quantity
            sku.revenueBase = scaleAmount(sku.revenueBase.add(item.amountBase))
        }
    }

    private fun applyCostMovement(
        fact: CostMovementFact,
        overviewMap: MutableMap<LocalDate, OverviewDelta>,
        skuMap: MutableMap<SkuSalesKey, SkuSalesDelta>,
        snapshotMap: MutableMap<WarehouseSkuKey, InventorySnapshotCandidate>,
    ) {
        when (fact.category) {
            CostMovementCategory.COGS -> {
                val cogs = scaleAmount(fact.costDeltaBase.abs())
                val ov = overviewMap.getOrPut(fact.statDate) { OverviewDelta() }
                ov.cogsBase = scaleAmount(ov.cogsBase.add(cogs))

                val skuKey = SkuSalesKey(fact.statDate, SkuDimensionType.SKU, fact.skuCode)
                val sku = skuMap.getOrPut(skuKey) { SkuSalesDelta() }
                sku.cogsBase = scaleAmount(sku.cogsBase.add(cogs))
                sku.salesQty += abs(fact.qtyDelta)
            }
            CostMovementCategory.ADJUSTMENT -> {
                val adjust = scaleAmount(fact.costDeltaBase)
                val ov = overviewMap.getOrPut(fact.statDate) { OverviewDelta() }
                ov.costAdjustBase = scaleAmount(ov.costAdjustBase.add(adjust))

                val skuKey = SkuSalesKey(fact.statDate, SkuDimensionType.SKU, fact.skuCode)
                val sku = skuMap.getOrPut(skuKey) { SkuSalesDelta() }
                sku.adjustBase = scaleAmount(sku.adjustBase.add(adjust))
            }
            CostMovementCategory.PURCHASE_IN,
            CostMovementCategory.RETURN_OUT,
            CostMovementCategory.OTHER,
            -> {
                // 采购/退货金额由结算事实驱动，其他库存异动仅刷新存货货值快照，不重复累加 COGS
            }
        }

        val snap = fact.snapshotAfter ?: return
        mergeInventorySnapshot(fact, snap, snapshotMap)
    }

    private fun mergeInventorySnapshot(
        fact: CostMovementFact,
        snap: InventorySnapshotAfter,
        snapshotMap: MutableMap<WarehouseSkuKey, InventorySnapshotCandidate>,
    ) {
        val key = WarehouseSkuKey(fact.warehouseCode, fact.skuCode)
        val candidate = InventorySnapshotCandidate(
            warehouseCode = fact.warehouseCode,
            skuCode = fact.skuCode,
            onHandQty = snap.onHandQty,
            totalCostBase = scaleAmount(snap.totalCostBase),
            movingAvgUnitCost = scaleUnitCost(snap.movingAvgUnitCost),
            lastLedgerSeq = snap.ledgerSeq,
            projectionEpoch = snap.projectionEpoch,
            snapshotVersion = snap.snapshotVersion,
            lastEventAt = fact.occurredAt,
        )
        val existing = snapshotMap[key]
        if (existing == null || isNewerOrEqualEpoch(candidate, existing)) {
            snapshotMap[key] = candidate
        }
    }

    private fun isNewerOrEqualEpoch(
        incoming: InventorySnapshotCandidate,
        existing: InventorySnapshotCandidate,
    ): Boolean = incoming.lastLedgerSeq > existing.lastLedgerSeq ||
        (incoming.lastLedgerSeq == existing.lastLedgerSeq && incoming.projectionEpoch >= existing.projectionEpoch)

    private fun applyProcurement(
        fact: ProcurementFact,
        overviewMap: MutableMap<LocalDate, OverviewDelta>,
    ) {
        val ov = overviewMap.getOrPut(fact.statDate) { OverviewDelta() }
        when (fact.procurementType) {
            ProcurementFactType.INBOUND -> ov.purchaseInBase = scaleAmount(ov.purchaseInBase.add(fact.amountBase))
            ProcurementFactType.RETURN -> ov.purchaseReturnBase = scaleAmount(ov.purchaseReturnBase.add(fact.amountBase.abs()))
            ProcurementFactType.EXTRA_COST -> ov.extraCostBase = scaleAmount(ov.extraCostBase.add(fact.amountBase))
            ProcurementFactType.PRICE_ADJUST -> ov.priceAdjustBase = scaleAmount(ov.priceAdjustBase.add(fact.amountBase))
        }
    }

    private fun applyFulfillmentMilestone(
        fact: FulfillmentMilestoneFact,
        overviewMap: MutableMap<LocalDate, OverviewDelta>,
    ) {
        val ov = overviewMap.getOrPut(fact.statDate) { OverviewDelta() }
        when (fact.milestoneType) {
            FulfillmentMilestoneType.SHIPMENT_COMPLETED -> {
                // 头程运费已由 ShipmentFreightSettlementRequested 统一入账，这里仅累计签收货件数
                ov.shipmentsCompletedCount += fact.completedCount
            }
            FulfillmentMilestoneType.TRANSFER_COMPLETED -> {
                ov.transfersCompletedCount += fact.completedCount
                ov.transferItemsQty += fact.itemsQty
            }
        }
    }
}
