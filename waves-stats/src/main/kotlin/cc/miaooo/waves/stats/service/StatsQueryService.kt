package cc.miaooo.waves.stats.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.cache.StatsReadCache
import cc.miaooo.waves.stats.dto.StatsFulfillmentResponse
import cc.miaooo.waves.stats.dto.StatsInventoryValuationItem
import cc.miaooo.waves.stats.dto.StatsInventoryValuationResponse
import cc.miaooo.waves.stats.dto.StatsOverviewPreviousPeriod
import cc.miaooo.waves.stats.dto.StatsOverviewResponse
import cc.miaooo.waves.stats.dto.StatsShopItem
import cc.miaooo.waves.stats.dto.StatsShopsResponse
import cc.miaooo.waves.stats.dto.StatsTopSkuItem
import cc.miaooo.waves.stats.dto.StatsTopSkusResponse
import cc.miaooo.waves.stats.dto.StatsTrendPoint
import cc.miaooo.waves.stats.dto.StatsTrendsResponse
import cc.miaooo.waves.stats.dto.StatsWarehouseValuation
import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.repository.StatsDailyOverviewRepository
import cc.miaooo.waves.stats.repository.StatsDailyShopSalesRepository
import cc.miaooo.waves.stats.repository.StatsDailySkuSalesRepository
import cc.miaooo.waves.stats.repository.StatsInventoryValuationRepository
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleAmount
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleUnitCost
import com.fasterxml.jackson.core.type.TypeReference
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 统计中心读模型查询服务：全部 6 个经营看板接口统一走版本化 Redis 读缓存
 *（含当日实时区间短 TTL，纯历史区间长 TTL；Redis 不可用时无感降级直查仓储）。
 */
@Service
class StatsQueryService(
    private val overviewRepository: StatsDailyOverviewRepository,
    private val shopSalesRepository: StatsDailyShopSalesRepository,
    private val skuSalesRepository: StatsDailySkuSalesRepository,
    private val inventoryValuationRepository: StatsInventoryValuationRepository,
    private val readCache: StatsReadCache,
    private val clock: Clock,
) {

    fun getOverview(from: LocalDate?, to: LocalDate?): StatsOverviewResponse {
        val (fromDate, toDate, today) = resolveDateRange(from, to)
        val includesToday = !toDate.isBefore(today)
        return readCache.getOrLoad(
            endpoint = "overview",
            paramsKey = "$fromDate:$toDate",
            includesToday = includesToday,
            typeRef = object : TypeReference<StatsOverviewResponse>() {},
        ) {
            val days = ChronoUnit.DAYS.between(fromDate, toDate) + 1
            val prevTo = fromDate.minusDays(1)
            val prevFrom = prevTo.minusDays(days - 1)

            val currentAgg = aggregateOverview(overviewRepository.findByDateRange(fromDate, toDate))
            val prevAgg = aggregateOverview(overviewRepository.findByDateRange(prevFrom, prevTo))
            val snapshots = inventoryValuationRepository.findAll(null)
            val invTotalValue = snapshots.fold(zeroAmount()) { acc, s -> scaleAmount(acc.add(s.totalCostBase)) }
            val invTotalQty = snapshots.sumOf { it.onHandQty }

            StatsOverviewResponse(
                fromDate = fromDate,
                toDate = toDate,
                receivableBase = currentAgg.receivableBase,
                gmvEstimateBase = currentAgg.gmvEstimateBase,
                cogsBase = currentAgg.cogsBase,
                freightBase = currentAgg.freightBase,
                grossProfitBase = currentAgg.grossProfitBase,
                grossMarginRate = currentAgg.grossMarginRate,
                orderCount = currentAgg.orderCount,
                orderUnits = currentAgg.orderUnits,
                purchaseInBase = currentAgg.purchaseInBase,
                purchaseReturnBase = currentAgg.purchaseReturnBase,
                extraCostBase = currentAgg.extraCostBase,
                priceAdjustBase = currentAgg.priceAdjustBase,
                costAdjustBase = currentAgg.costAdjustBase,
                inventoryTotalValueBase = invTotalValue,
                inventoryTotalQty = invTotalQty,
                previous = StatsOverviewPreviousPeriod(
                    fromDate = prevFrom,
                    toDate = prevTo,
                    receivableBase = prevAgg.receivableBase,
                    gmvEstimateBase = prevAgg.gmvEstimateBase,
                    cogsBase = prevAgg.cogsBase,
                    freightBase = prevAgg.freightBase,
                    grossProfitBase = prevAgg.grossProfitBase,
                    grossMarginRate = prevAgg.grossMarginRate,
                    orderCount = prevAgg.orderCount,
                    orderUnits = prevAgg.orderUnits,
                ),
            )
        }
    }

    fun getTrends(from: LocalDate?, to: LocalDate?): StatsTrendsResponse {
        val (fromDate, toDate, today) = resolveDateRange(from, to)
        val includesToday = !toDate.isBefore(today)
        return readCache.getOrLoad(
            endpoint = "trends",
            paramsKey = "$fromDate:$toDate",
            includesToday = includesToday,
            typeRef = object : TypeReference<StatsTrendsResponse>() {},
        ) {
            val byDate = overviewRepository.findByDateRange(fromDate, toDate).associateBy { it.statDate }
            val points = mutableListOf<StatsTrendPoint>()
            var cursor = fromDate
            while (!cursor.isAfter(toDate)) {
                val row = byDate[cursor]
                if (row == null) {
                    points.add(
                        StatsTrendPoint(
                            statDate = cursor,
                            receivableBase = zeroAmount(),
                            gmvEstimateBase = zeroAmount(),
                            cogsBase = zeroAmount(),
                            freightBase = zeroAmount(),
                            grossProfitBase = zeroAmount(),
                            orderCount = 0,
                            orderUnits = 0,
                        ),
                    )
                } else {
                    val rec = scaleAmount(row.receivableBase)
                    val cogs = scaleAmount(row.cogsBase)
                    val freight = scaleAmount(row.freightBase)
                    points.add(
                        StatsTrendPoint(
                            statDate = cursor,
                            receivableBase = rec,
                            gmvEstimateBase = scaleAmount(row.gmvEstimateBase),
                            cogsBase = cogs,
                            freightBase = freight,
                            grossProfitBase = scaleAmount(rec.subtract(cogs).subtract(freight)),
                            orderCount = row.orderCount,
                            orderUnits = row.orderUnits,
                        ),
                    )
                }
                cursor = cursor.plusDays(1)
            }
            StatsTrendsResponse(fromDate = fromDate, toDate = toDate, points = points)
        }
    }

    fun getShops(from: LocalDate?, to: LocalDate?, salesPlatform: String?): StatsShopsResponse {
        val (fromDate, toDate, today) = resolveDateRange(from, to)
        val normalizedPlatform = normalizePlatform(salesPlatform)
        val includesToday = !toDate.isBefore(today)
        return readCache.getOrLoad(
            endpoint = "shops",
            paramsKey = "$fromDate:$toDate:${normalizedPlatform ?: "ALL"}",
            includesToday = includesToday,
            typeRef = object : TypeReference<StatsShopsResponse>() {},
        ) {
            val rows = shopSalesRepository.findByDateRange(fromDate, toDate, normalizedPlatform)
            data class ShopAcc(
                val salesPlatform: String,
                val shopCode: String,
                var orderCount: Int = 0,
                var orderUnits: Int = 0,
                var gmv: BigDecimal = zeroAmount(),
            )
            val grouped = linkedMapOf<String, ShopAcc>()
            for (row in rows) {
                val key = "${row.salesPlatform}|${row.shopCode}"
                val acc = grouped.getOrPut(key) { ShopAcc(row.salesPlatform, row.shopCode) }
                acc.orderCount += row.orderCount
                acc.orderUnits += row.orderUnits
                acc.gmv = scaleAmount(acc.gmv.add(row.gmvEstimateBase))
            }

            val totalGmv = grouped.values.fold(zeroAmount()) { acc, s -> scaleAmount(acc.add(s.gmv)) }
            val totalOrders = grouped.values.sumOf { it.orderCount }
            val totalUnits = grouped.values.sumOf { it.orderUnits }

            val items = grouped.values
                .map { acc ->
                    val aov = if (acc.orderCount > 0) {
                        acc.gmv.divide(BigDecimal.valueOf(acc.orderCount.toLong()), 4, RoundingMode.HALF_UP)
                    } else {
                        zeroAmount()
                    }
                    StatsShopItem(
                        salesPlatform = acc.salesPlatform,
                        shopCode = acc.shopCode,
                        orderCount = acc.orderCount,
                        orderUnits = acc.orderUnits,
                        gmvEstimateBase = acc.gmv,
                        averageOrderValueBase = aov,
                        shareRate = safeRatio(acc.gmv, totalGmv),
                    )
                }
                .sortedWith(
                    compareByDescending<StatsShopItem> { it.gmvEstimateBase }
                        .thenByDescending { it.orderCount }
                        .thenBy { it.shopCode },
                )

            StatsShopsResponse(
                fromDate = fromDate,
                toDate = toDate,
                salesPlatform = normalizedPlatform,
                totalGmvEstimateBase = totalGmv,
                totalOrderCount = totalOrders,
                totalOrderUnits = totalUnits,
                shops = items,
            )
        }
    }

    fun getTopSkus(
        from: LocalDate?,
        to: LocalDate?,
        dimension: String,
        sort: String,
        limit: Int,
    ): StatsTopSkusResponse {
        val (fromDate, toDate, today) = resolveDateRange(from, to)
        val dimEnum = parseDimension(dimension)
        val normalizedSort = parseSort(sort)
        if (limit !in 1..MAX_TOP_LIMIT) {
            throw BusinessException(
                BusinessException.STATS_UNSUPPORTED_DIMENSION,
                "limit 必须在 1..$MAX_TOP_LIMIT 范围内（当前 $limit）",
            )
        }
        val includesToday = !toDate.isBefore(today)
        return readCache.getOrLoad(
            endpoint = "skus-top",
            paramsKey = "$fromDate:$toDate:${dimEnum.name}:$normalizedSort:$limit",
            includesToday = includesToday,
            typeRef = object : TypeReference<StatsTopSkusResponse>() {},
        ) {
            val rows = skuSalesRepository.findByDateRange(fromDate, toDate, dimEnum)
            data class SkuAcc(
                val skuKey: String,
                var salesQty: Int = 0,
                var revenueBase: BigDecimal = zeroAmount(),
                var cogsBase: BigDecimal = zeroAmount(),
                var adjustBase: BigDecimal = zeroAmount(),
            )
            val grouped = linkedMapOf<String, SkuAcc>()
            for (row in rows) {
                val acc = grouped.getOrPut(row.skuKey) { SkuAcc(row.skuKey) }
                acc.salesQty += row.salesQty
                acc.revenueBase = scaleAmount(acc.revenueBase.add(row.revenueBase))
                acc.cogsBase = scaleAmount(acc.cogsBase.add(row.cogsBase))
                acc.adjustBase = scaleAmount(acc.adjustBase.add(row.adjustBase))
            }

            val comparator: Comparator<StatsTopSkuItem> = when (normalizedSort) {
                "qty" -> compareByDescending<StatsTopSkuItem> { it.salesQty }
                    .thenByDescending { it.revenueBase }
                    .thenBy { it.skuKey }
                "cogs" -> compareByDescending<StatsTopSkuItem> { it.cogsBase }
                    .thenByDescending { it.salesQty }
                    .thenBy { it.skuKey }
                else -> compareByDescending<StatsTopSkuItem> { it.revenueBase }
                    .thenByDescending { it.salesQty }
                    .thenBy { it.skuKey }
            }

            val items = grouped.values
                .map {
                    StatsTopSkuItem(
                        skuKey = it.skuKey,
                        salesQty = it.salesQty,
                        revenueBase = it.revenueBase,
                        cogsBase = it.cogsBase,
                        adjustBase = it.adjustBase,
                    )
                }
                .sortedWith(comparator)
                .take(limit)

            StatsTopSkusResponse(
                fromDate = fromDate,
                toDate = toDate,
                dimension = dimEnum.name,
                sort = normalizedSort,
                limit = limit,
                items = items,
            )
        }
    }

    fun getInventoryValuation(
        warehouseCode: String?,
        page: Int,
        size: Int,
    ): StatsInventoryValuationResponse {
        if (page < 0 || size !in 1..MAX_PAGE_SIZE) {
            throw BusinessException(
                BusinessException.STATS_UNSUPPORTED_DIMENSION,
                "分页参数非法: page=$page, size=$size（要求 page >= 0, 1 <= size <= $MAX_PAGE_SIZE）",
            )
        }
        val normalizedWh = warehouseCode?.trim()?.takeIf { it.isNotEmpty() }
        return readCache.getOrLoad(
            endpoint = "inventory-valuation",
            paramsKey = "${normalizedWh ?: "ALL"}:$page:$size",
            includesToday = true,
            typeRef = object : TypeReference<StatsInventoryValuationResponse>() {},
        ) {
            val all = inventoryValuationRepository.findAll(normalizedWh)
            val totalCost = all.fold(zeroAmount()) { acc, s -> scaleAmount(acc.add(s.totalCostBase)) }
            val totalQty = all.sumOf { it.onHandQty }

            val warehouses = all.groupBy { it.warehouseCode }
                .entries
                .map { (wh, list) ->
                    val whCost = list.fold(zeroAmount()) { acc, s -> scaleAmount(acc.add(s.totalCostBase)) }
                    StatsWarehouseValuation(
                        warehouseCode = wh,
                        skuCount = list.size,
                        onHandQty = list.sumOf { it.onHandQty },
                        totalCostBase = whCost,
                        shareRate = safeRatio(whCost, totalCost),
                    )
                }
                .sortedWith(
                    compareByDescending<StatsWarehouseValuation> { it.totalCostBase }
                        .thenBy { it.warehouseCode },
                )

            val sorted = all.sortedWith(
                compareByDescending<cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot> { it.totalCostBase }
                    .thenBy { it.warehouseCode }
                    .thenBy { it.skuCode },
            )
            val fromIndex = (page.toLong() * size.toLong()).coerceAtMost(sorted.size.toLong()).toInt()
            val toIndex = (fromIndex.toLong() + size.toLong()).coerceAtMost(sorted.size.toLong()).toInt()
            val pagedItems = sorted.subList(fromIndex, toIndex).map { s ->
                StatsInventoryValuationItem(
                    warehouseCode = s.warehouseCode,
                    skuCode = s.skuCode,
                    onHandQty = s.onHandQty,
                    totalCostBase = scaleAmount(s.totalCostBase),
                    movingAvgUnitCost = scaleUnitCost(s.movingAvgUnitCost),
                    lastLedgerSeq = s.lastLedgerSeq,
                    lastEventAt = s.lastEventAt,
                )
            }

            StatsInventoryValuationResponse(
                warehouseCode = normalizedWh,
                totalOnHandQty = totalQty,
                totalCostBase = totalCost,
                skuCount = all.size,
                warehouses = warehouses,
                items = PageResponse(
                    content = pagedItems,
                    total = sorted.size.toLong(),
                    page = page,
                    size = size,
                ),
            )
        }
    }

    fun getFulfillment(from: LocalDate?, to: LocalDate?): StatsFulfillmentResponse {
        val (fromDate, toDate, today) = resolveDateRange(from, to)
        val includesToday = !toDate.isBefore(today)
        return readCache.getOrLoad(
            endpoint = "fulfillment",
            paramsKey = "$fromDate:$toDate",
            includesToday = includesToday,
            typeRef = object : TypeReference<StatsFulfillmentResponse>() {},
        ) {
            val rows = overviewRepository.findByDateRange(fromDate, toDate)
            val purchaseIn = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.purchaseInBase)) }
            val purchaseReturn = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.purchaseReturnBase)) }
            val extraCost = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.extraCostBase)) }
            val priceAdjust = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.priceAdjustBase)) }
            StatsFulfillmentResponse(
                fromDate = fromDate,
                toDate = toDate,
                shipmentsCompletedCount = rows.sumOf { it.shipmentsCompletedCount },
                transfersCompletedCount = rows.sumOf { it.transfersCompletedCount },
                transferItemsQty = rows.sumOf { it.transferItemsQty },
                purchaseInBase = purchaseIn,
                purchaseReturnBase = purchaseReturn,
                netPurchaseBase = scaleAmount(purchaseIn.subtract(purchaseReturn)),
                extraCostBase = extraCost,
                priceAdjustBase = priceAdjust,
            )
        }
    }

    private data class OverviewAggregate(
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
    )

    private fun aggregateOverview(rows: List<StatsDailyOverview>): OverviewAggregate {
        val receivable = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.receivableBase)) }
        val gmv = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.gmvEstimateBase)) }
        val cogs = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.cogsBase)) }
        val freight = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.freightBase)) }
        val grossProfit = scaleAmount(receivable.subtract(cogs).subtract(freight))
        val marginRate = safeRatio(grossProfit, receivable)
        return OverviewAggregate(
            receivableBase = receivable,
            gmvEstimateBase = gmv,
            cogsBase = cogs,
            freightBase = freight,
            grossProfitBase = grossProfit,
            grossMarginRate = marginRate,
            orderCount = rows.sumOf { it.orderCount },
            orderUnits = rows.sumOf { it.orderUnits },
            purchaseInBase = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.purchaseInBase)) },
            purchaseReturnBase = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.purchaseReturnBase)) },
            extraCostBase = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.extraCostBase)) },
            priceAdjustBase = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.priceAdjustBase)) },
            costAdjustBase = rows.fold(zeroAmount()) { acc, r -> scaleAmount(acc.add(r.costAdjustBase)) },
        )
    }

    private fun resolveDateRange(from: LocalDate?, to: LocalDate?): Triple<LocalDate, LocalDate, LocalDate> {
        val today = LocalDate.now(clock)
        val toDate = to ?: today
        val fromDate = from ?: toDate.minusDays(DEFAULT_RANGE_DAYS - 1)
        if (fromDate.isAfter(toDate)) {
            throw BusinessException(
                BusinessException.STATS_INVALID_DATE_RANGE,
                "起始日期不能晚于结束日期: from=$fromDate, to=$toDate",
            )
        }
        val days = ChronoUnit.DAYS.between(fromDate, toDate) + 1
        if (days > MAX_RANGE_DAYS) {
            throw BusinessException(
                BusinessException.STATS_INVALID_DATE_RANGE,
                "查询日期跨度不能超过 $MAX_RANGE_DAYS 天（当前 $days 天）",
            )
        }
        return Triple(fromDate, toDate, today)
    }

    private fun normalizePlatform(salesPlatform: String?): String? {
        val raw = salesPlatform?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val matched = SalesPlatform.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: throw BusinessException(
                BusinessException.STATS_UNSUPPORTED_DIMENSION,
                "不支持的销售平台筛选: $salesPlatform",
            )
        return matched.name
    }

    private fun parseDimension(raw: String): SkuDimensionType =
        SkuDimensionType.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
            ?: throw BusinessException(
                BusinessException.STATS_UNSUPPORTED_DIMENSION,
                "不支持的 SKU 维度: $raw（仅支持 PLATFORM_SKU 或 SKU）",
            )

    private fun parseSort(raw: String): String {
        val normalized = raw.trim().lowercase()
        if (normalized !in SUPPORTED_SORTS) {
            throw BusinessException(
                BusinessException.STATS_UNSUPPORTED_DIMENSION,
                "不支持的排序字段: $raw（仅支持 revenue / qty / cogs）",
            )
        }
        return normalized
    }

    private fun safeRatio(numerator: BigDecimal, denominator: BigDecimal): BigDecimal =
        if (denominator.signum() > 0) {
            numerator.divide(denominator, 4, RoundingMode.HALF_UP)
        } else {
            zeroAmount()
        }

    private fun zeroAmount(): BigDecimal = scaleAmount(BigDecimal.ZERO)

    companion object {
        const val DEFAULT_RANGE_DAYS = 7L
        const val MAX_RANGE_DAYS = 366L
        const val MAX_TOP_LIMIT = 100
        const val MAX_PAGE_SIZE = 200
        private val SUPPORTED_SORTS = setOf("revenue", "qty", "cogs")
    }
}
