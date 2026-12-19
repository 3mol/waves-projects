package cc.miaooo.waves.stats.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.cache.StatsReadCache
import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.entity.StatsDailyShopSales
import cc.miaooo.waves.stats.entity.StatsDailySkuSales
import cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailyOverviewRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailyShopSalesRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailySkuSalesRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsInventoryValuationRepository
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.beans.factory.ObjectProvider
import org.springframework.data.redis.core.StringRedisTemplate
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class StatsQueryServiceTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 19)
    private val clock = Clock.fixed(Instant.parse("2026-12-19T04:00:00Z"), zone)

    @Suppress("UNCHECKED_CAST")
    private fun disabledCache() = StatsReadCache(
        redisTemplateProvider = mock(ObjectProvider::class.java) as ObjectProvider<StringRedisTemplate>,
        objectMapper = jacksonObjectMapper().findAndRegisterModules(),
        enabled = false,
        realtimeTtlSeconds = 20,
        historicalTtlSeconds = 900,
    )

    private fun buildService(): Triple<StatsQueryService, InMemoryStatsDailyOverviewRepository, InMemoryStatsInventoryValuationRepository> {
        val overview = InMemoryStatsDailyOverviewRepository()
        val shop = InMemoryStatsDailyShopSalesRepository()
        val sku = InMemoryStatsDailySkuSalesRepository()
        val inventory = InMemoryStatsInventoryValuationRepository()

        // 当前 7 天区间：12-13 .. 12-19
        overview.save(
            StatsDailyOverview().apply {
                statDate = today.minusDays(2)
                orderCount = 4
                orderUnits = 10
                gmvEstimateBase = BigDecimal("1000.0000")
                receivableBase = BigDecimal("900.0000")
                cogsBase = BigDecimal("400.0000")
                freightBase = BigDecimal("50.0000")
                purchaseInBase = BigDecimal("600.0000")
                purchaseReturnBase = BigDecimal("100.0000")
                extraCostBase = BigDecimal("25.0000")
                priceAdjustBase = BigDecimal("-10.0000")
                costAdjustBase = BigDecimal("15.0000")
                shipmentsCompletedCount = 2
                transfersCompletedCount = 1
                transferItemsQty = 30
            },
        )
        overview.save(
            StatsDailyOverview().apply {
                statDate = today
                orderCount = 1
                orderUnits = 2
                gmvEstimateBase = BigDecimal("200.0000")
                receivableBase = BigDecimal("100.0000")
                cogsBase = BigDecimal("40.0000")
                freightBase = BigDecimal("10.0000")
            },
        )
        // 前周期：12-06 .. 12-12
        overview.save(
            StatsDailyOverview().apply {
                statDate = today.minusDays(10)
                orderCount = 2
                orderUnits = 4
                gmvEstimateBase = BigDecimal("500.0000")
                receivableBase = BigDecimal("500.0000")
                cogsBase = BigDecimal("200.0000")
                freightBase = BigDecimal("50.0000")
            },
        )

        shop.save(StatsDailyShopSales().apply { statDate = today; salesPlatform = "AMAZON"; shopCode = "AMZ-1"; orderCount = 2; orderUnits = 4; gmvEstimateBase = BigDecimal("600.0000") })
        shop.save(StatsDailyShopSales().apply { statDate = today.minusDays(1); salesPlatform = "AMAZON"; shopCode = "AMZ-1"; orderCount = 1; orderUnits = 2; gmvEstimateBase = BigDecimal("200.0000") })
        shop.save(StatsDailyShopSales().apply { statDate = today; salesPlatform = "SHOPIFY"; shopCode = "SPF-1"; orderCount = 1; orderUnits = 1; gmvEstimateBase = BigDecimal("200.0000") })

        sku.save(StatsDailySkuSales().apply { statDate = today; dimensionType = SkuDimensionType.PLATFORM_SKU; skuKey = "PSKU-A"; salesQty = 5; revenueBase = BigDecimal("500.0000") })
        sku.save(StatsDailySkuSales().apply { statDate = today.minusDays(1); dimensionType = SkuDimensionType.PLATFORM_SKU; skuKey = "PSKU-A"; salesQty = 3; revenueBase = BigDecimal("300.0000") })
        sku.save(StatsDailySkuSales().apply { statDate = today; dimensionType = SkuDimensionType.PLATFORM_SKU; skuKey = "PSKU-B"; salesQty = 12; revenueBase = BigDecimal("200.0000") })
        sku.save(StatsDailySkuSales().apply { statDate = today; dimensionType = SkuDimensionType.SKU; skuKey = "SKU-X"; salesQty = 4; cogsBase = BigDecimal("400.0000"); adjustBase = BigDecimal("10.0000") })
        sku.save(StatsDailySkuSales().apply { statDate = today; dimensionType = SkuDimensionType.SKU; skuKey = "SKU-Y"; salesQty = 9; cogsBase = BigDecimal("150.0000") })

        val eventAt = LocalDateTime.of(2026, 12, 19, 10, 0)
        inventory.saveIfNewer(StatsInventoryValuationSnapshot().apply { warehouseCode = "WH-A"; skuCode = "SKU-1"; onHandQty = 10; totalCostBase = BigDecimal("500.0000"); movingAvgUnitCost = BigDecimal("50.000000"); lastLedgerSeq = 3L; lastEventAt = eventAt })
        inventory.saveIfNewer(StatsInventoryValuationSnapshot().apply { warehouseCode = "WH-A"; skuCode = "SKU-2"; onHandQty = 5; totalCostBase = BigDecimal("300.0000"); movingAvgUnitCost = BigDecimal("60.000000"); lastLedgerSeq = 2L; lastEventAt = eventAt })
        inventory.saveIfNewer(StatsInventoryValuationSnapshot().apply { warehouseCode = "WH-B"; skuCode = "SKU-1"; onHandQty = 2; totalCostBase = BigDecimal("200.0000"); movingAvgUnitCost = BigDecimal("100.000000"); lastLedgerSeq = 1L; lastEventAt = eventAt })

        return Triple(StatsQueryService(overview, shop, sku, inventory, disabledCache(), clock), overview, inventory)
    }

    @Test
    fun `computes overview with previous period, gross margin conservation, and inventory total`() {
        val (service) = buildService()
        val ov = service.getOverview(null, null)

        assertEquals(today.minusDays(6), ov.fromDate)
        assertEquals(today, ov.toDate)
        assertEquals(BigDecimal("1000.0000"), ov.receivableBase)
        assertEquals(BigDecimal("1200.0000"), ov.gmvEstimateBase)
        assertEquals(BigDecimal("440.0000"), ov.cogsBase)
        assertEquals(BigDecimal("60.0000"), ov.freightBase)
        assertEquals(BigDecimal("500.0000"), ov.grossProfitBase)
        assertEquals(BigDecimal("0.5000"), ov.grossMarginRate)
        assertEquals(BigDecimal("1000.0000"), ov.inventoryTotalValueBase)
        assertEquals(17, ov.inventoryTotalQty)

        assertEquals(today.minusDays(13), ov.previous.fromDate)
        assertEquals(today.minusDays(7), ov.previous.toDate)
        assertEquals(BigDecimal("500.0000"), ov.previous.receivableBase)
        assertEquals(BigDecimal("250.0000"), ov.previous.grossProfitBase)
        assertEquals(BigDecimal("0.5000"), ov.previous.grossMarginRate)

        // 零营收历史区间：毛利率安全归零
        val zeroOv = service.getOverview(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 3))
        assertEquals(BigDecimal("0.0000"), zeroOv.grossMarginRate)
        assertEquals(BigDecimal("0.0000"), zeroOv.grossProfitBase)
    }

    @Test
    fun `fills missing trend dates with zeroes and computes daily gross profit`() {
        val (service) = buildService()
        val trends = service.getTrends(today.minusDays(2), today)
        assertEquals(3, trends.points.size)
        assertEquals(BigDecimal("450.0000"), trends.points[0].grossProfitBase)
        assertEquals(BigDecimal("0.0000"), trends.points[1].receivableBase)
        assertEquals(0, trends.points[1].orderCount)
        assertEquals(BigDecimal("50.0000"), trends.points[2].grossProfitBase)
    }

    @Test
    fun `aggregates shops, platform filter, top skus by dimension and sort, valuation paging, and fulfillment`() {
        val (service) = buildService()

        val allShops = service.getShops(null, null, null)
        assertEquals(2, allShops.shops.size)
        assertEquals("AMZ-1", allShops.shops[0].shopCode)
        assertEquals(BigDecimal("800.0000"), allShops.shops[0].gmvEstimateBase)
        assertEquals(BigDecimal("0.8000"), allShops.shops[0].shareRate)
        assertEquals(BigDecimal("266.6667"), allShops.shops[0].averageOrderValueBase)

        val amzOnly = service.getShops(null, null, "amazon")
        assertEquals(1, amzOnly.shops.size)
        assertEquals("AMAZON", amzOnly.salesPlatform)
        assertEquals(BigDecimal("1.0000"), amzOnly.shops[0].shareRate)

        val topByRev = service.getTopSkus(null, null, "PLATFORM_SKU", "revenue", 10)
        assertEquals(listOf("PSKU-A", "PSKU-B"), topByRev.items.map { it.skuKey })
        assertEquals(8, topByRev.items[0].salesQty)

        val topByQty = service.getTopSkus(null, null, "PLATFORM_SKU", "qty", 1)
        assertEquals(listOf("PSKU-B"), topByQty.items.map { it.skuKey })

        val topByCogs = service.getTopSkus(null, null, "SKU", "cogs", 10)
        assertEquals(listOf("SKU-X", "SKU-Y"), topByCogs.items.map { it.skuKey })
        assertEquals(BigDecimal("400.0000"), topByCogs.items[0].cogsBase)

        val invPage0 = service.getInventoryValuation(null, 0, 2)
        assertEquals(3L, invPage0.items.total)
        assertEquals(2, invPage0.items.content.size)
        assertEquals("WH-A", invPage0.warehouses[0].warehouseCode)
        assertEquals(BigDecimal("0.8000"), invPage0.warehouses[0].shareRate)

        val invWhB = service.getInventoryValuation("WH-B", 0, 10)
        assertEquals(1, invWhB.skuCount)
        assertEquals(BigDecimal("200.0000"), invWhB.totalCostBase)

        val ful = service.getFulfillment(null, null)
        assertEquals(2, ful.shipmentsCompletedCount)
        assertEquals(1, ful.transfersCompletedCount)
        assertEquals(30, ful.transferItemsQty)
        assertEquals(BigDecimal("500.0000"), ful.netPurchaseBase)
    }

    @Test
    fun `validates invalid date ranges, platform, dimension, sort, limit, and page parameters`() {
        val (service) = buildService()
        assertEquals(
            BusinessException.STATS_INVALID_DATE_RANGE,
            assertThrows(BusinessException::class.java) { service.getOverview(today, today.minusDays(1)) }.code,
        )
        assertEquals(
            BusinessException.STATS_INVALID_DATE_RANGE,
            assertThrows(BusinessException::class.java) { service.getTrends(today.minusDays(400), today) }.code,
        )
        assertEquals(
            BusinessException.STATS_UNSUPPORTED_DIMENSION,
            assertThrows(BusinessException::class.java) { service.getShops(null, null, "UNKNOWN_PLAT") }.code,
        )
        assertEquals(
            BusinessException.STATS_UNSUPPORTED_DIMENSION,
            assertThrows(BusinessException::class.java) { service.getTopSkus(null, null, "BAD_DIM", "revenue", 10) }.code,
        )
        assertEquals(
            BusinessException.STATS_UNSUPPORTED_DIMENSION,
            assertThrows(BusinessException::class.java) { service.getTopSkus(null, null, "SKU", "badSort", 10) }.code,
        )
        assertEquals(
            BusinessException.STATS_UNSUPPORTED_DIMENSION,
            assertThrows(BusinessException::class.java) { service.getTopSkus(null, null, "SKU", "cogs", 0) }.code,
        )
        assertEquals(
            BusinessException.STATS_UNSUPPORTED_DIMENSION,
            assertThrows(BusinessException::class.java) { service.getInventoryValuation(null, -1, 20) }.code,
        )
        assertTrue(service.getInventoryValuation(null, 5, 20).items.content.isEmpty())
    }
}
