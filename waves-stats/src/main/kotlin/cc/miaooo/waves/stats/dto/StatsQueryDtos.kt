package cc.miaooo.waves.stats.dto

import cc.miaooo.waves.common.dto.PageResponse
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

data class StatsOverviewPreviousPeriod(
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val receivableBase: BigDecimal,
    val gmvEstimateBase: BigDecimal,
    val cogsBase: BigDecimal,
    val freightBase: BigDecimal,
    val grossProfitBase: BigDecimal,
    val grossMarginRate: BigDecimal,
    val orderCount: Int,
    val orderUnits: Int,
)

data class StatsOverviewResponse(
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val receivableBase: BigDecimal,
    val gmvEstimateBase: BigDecimal,
    val cogsBase: BigDecimal,
    val freightBase: BigDecimal,
    val grossProfitBase: BigDecimal,
    val grossMarginRate: BigDecimal,
    val orderCount: Int,
    val orderUnits: Int,
    val purchaseInBase: BigDecimal,
    val purchaseReturnBase: BigDecimal,
    val extraCostBase: BigDecimal,
    val priceAdjustBase: BigDecimal,
    val costAdjustBase: BigDecimal,
    val inventoryTotalValueBase: BigDecimal,
    val inventoryTotalQty: Int,
    val previous: StatsOverviewPreviousPeriod,
)

data class StatsTrendPoint(
    val statDate: LocalDate,
    val receivableBase: BigDecimal,
    val gmvEstimateBase: BigDecimal,
    val cogsBase: BigDecimal,
    val freightBase: BigDecimal,
    val grossProfitBase: BigDecimal,
    val orderCount: Int,
    val orderUnits: Int,
)

data class StatsTrendsResponse(
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val points: List<StatsTrendPoint>,
)

data class StatsShopItem(
    val salesPlatform: String,
    val shopCode: String,
    val orderCount: Int,
    val orderUnits: Int,
    val gmvEstimateBase: BigDecimal,
    val averageOrderValueBase: BigDecimal,
    val shareRate: BigDecimal,
)

data class StatsShopsResponse(
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val salesPlatform: String?,
    val totalGmvEstimateBase: BigDecimal,
    val totalOrderCount: Int,
    val totalOrderUnits: Int,
    val shops: List<StatsShopItem>,
)

data class StatsTopSkuItem(
    val skuKey: String,
    val salesQty: Int,
    val revenueBase: BigDecimal,
    val cogsBase: BigDecimal,
    val adjustBase: BigDecimal,
)

data class StatsTopSkusResponse(
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val dimension: String,
    val sort: String,
    val limit: Int,
    val items: List<StatsTopSkuItem>,
)

data class StatsWarehouseValuation(
    val warehouseCode: String,
    val skuCount: Int,
    val onHandQty: Int,
    val totalCostBase: BigDecimal,
    val shareRate: BigDecimal,
)

data class StatsInventoryValuationItem(
    val warehouseCode: String,
    val skuCode: String,
    val onHandQty: Int,
    val totalCostBase: BigDecimal,
    val movingAvgUnitCost: BigDecimal,
    val lastLedgerSeq: Long,
    val lastEventAt: LocalDateTime,
)

data class StatsInventoryValuationResponse(
    val warehouseCode: String?,
    val totalOnHandQty: Int,
    val totalCostBase: BigDecimal,
    val skuCount: Int,
    val warehouses: List<StatsWarehouseValuation>,
    val items: PageResponse<StatsInventoryValuationItem>,
)

data class StatsFulfillmentResponse(
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val shipmentsCompletedCount: Int,
    val transfersCompletedCount: Int,
    val transferItemsQty: Int,
    val purchaseInBase: BigDecimal,
    val purchaseReturnBase: BigDecimal,
    val netPurchaseBase: BigDecimal,
    val extraCostBase: BigDecimal,
    val priceAdjustBase: BigDecimal,
)

data class StatsRebuildRequest(
    val fromDate: LocalDate? = null,
    val toDate: LocalDate? = null,
)
