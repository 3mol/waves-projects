package cc.miaooo.waves.stats.repository.inmemory

import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.entity.StatsDailyShopSales
import cc.miaooo.waves.stats.entity.StatsDailySkuSales
import cc.miaooo.waves.stats.entity.StatsFactJournal
import cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

class StatsInMemoryRepositoriesTest {

    @Test
    fun `fact journal deduplicates by eventId and factSeq and orders deterministically`() {
        val repo = InMemoryStatsFactJournalRepository()
        val d1 = LocalDate.of(2026, 12, 18)
        val d2 = LocalDate.of(2026, 12, 19)

        val e1 = StatsFactJournal().apply {
            eventId = "evt-1"
            factSeq = 0
            factType = "SALES_ORDER"
            sourceTopic = "PlatformOrderReceived"
            aggregateId = "PO-1"
            statDate = d2
            occurredAt = LocalDateTime.now()
            factPayloadJson = "{}"
        }
        val dup = StatsFactJournal().apply {
            eventId = "evt-1"
            factSeq = 0
            factType = "SALES_ORDER"
            sourceTopic = "PlatformOrderReceived"
            aggregateId = "PO-1"
            statDate = d2
        }
        val e2 = StatsFactJournal().apply {
            eventId = "evt-2"
            factSeq = 1
            factType = "COST_MOVEMENT"
            sourceTopic = "InventoryCostChanged"
            aggregateId = "WH-1:SKU-1"
            statDate = d1
        }

        assertNotNull(repo.saveIfAbsent(e1))
        assertNull(repo.saveIfAbsent(dup))
        assertNotNull(repo.saveIfAbsent(e2))
        assertEquals(2L, repo.count())
        assertEquals(listOf("evt-2", "evt-1"), repo.findAllOrdered().map { it.eventId })
        assertEquals(listOf("evt-2"), repo.findByDateRange(d1, d1).map { it.eventId })
    }

    @Test
    fun `overview, shop, and sku repositories support range filter and clearRange`() {
        val d1 = LocalDate.of(2026, 12, 10)
        val d2 = LocalDate.of(2026, 12, 19)

        val overview = InMemoryStatsDailyOverviewRepository()
        overview.save(StatsDailyOverview().apply { statDate = d1; orderCount = 2; gmvEstimateBase = BigDecimal("100.00") })
        overview.save(StatsDailyOverview().apply { statDate = d2; orderCount = 5; gmvEstimateBase = BigDecimal("500.00") })
        assertEquals(2, overview.findByDateRange(d1, d2).size)
        assertEquals(5, overview.findByDate(d2)?.orderCount)
        overview.deleteByDateRange(d1, d1)
        assertNull(overview.findByDate(d1))
        assertNotNull(overview.findByDate(d2))
        overview.deleteAll()
        assertEquals(0, overview.findByDateRange(d1, d2).size)

        val shop = InMemoryStatsDailyShopSalesRepository()
        shop.save(StatsDailyShopSales().apply { statDate = d1; salesPlatform = "AMAZON"; shopCode = "AMZ-1"; orderCount = 3 })
        shop.save(StatsDailyShopSales().apply { statDate = d2; salesPlatform = "SHOPIFY"; shopCode = "SPF-1"; orderCount = 4 })
        assertEquals(1, shop.findByDateRange(d1, d2, "amazon").size)
        assertEquals(3, shop.findByKey(d1, "AMAZON", "AMZ-1")?.orderCount)
        shop.deleteByDateRange(d1, d1)
        assertEquals(1, shop.findByDateRange(d1, d2).size)
        shop.deleteAll()
        assertEquals(0, shop.findByDateRange(d1, d2).size)

        val sku = InMemoryStatsDailySkuSalesRepository()
        sku.save(StatsDailySkuSales().apply { statDate = d1; dimensionType = SkuDimensionType.PLATFORM_SKU; skuKey = "PSKU-1"; salesQty = 10 })
        sku.save(StatsDailySkuSales().apply { statDate = d1; dimensionType = SkuDimensionType.SKU; skuKey = "SKU-1"; cogsBase = BigDecimal("40.00") })
        assertEquals(1, sku.findByDateRange(d1, d2, SkuDimensionType.PLATFORM_SKU).size)
        assertEquals(BigDecimal("40.00"), sku.findByKey(d1, SkuDimensionType.SKU, "SKU-1")?.cogsBase)
        sku.deleteByDateRange(d1, d2)
        assertEquals(0, sku.findByDateRange(d1, d2, SkuDimensionType.SKU).size)
        sku.save(StatsDailySkuSales().apply { statDate = d1; dimensionType = SkuDimensionType.SKU; skuKey = "SKU-2" })
        sku.deleteAll()
        assertEquals(0, sku.findByDateRange(d1, d2, SkuDimensionType.SKU).size)
    }

    @Test
    fun `inventory valuation rejects stale ledgerSeq updates`() {
        val repo = InMemoryStatsInventoryValuationRepository()
        val s10 = StatsInventoryValuationSnapshot().apply {
            warehouseCode = "WH-1"
            skuCode = "SKU-1"
            onHandQty = 20
            totalCostBase = BigDecimal("200.00")
            movingAvgUnitCost = BigDecimal("10.000000")
            lastLedgerSeq = 10L
            projectionEpoch = 1L
        }
        val stale5 = StatsInventoryValuationSnapshot().apply {
            warehouseCode = "WH-1"
            skuCode = "SKU-1"
            onHandQty = 5
            lastLedgerSeq = 5L
            projectionEpoch = 1L
        }
        val newerEpoch = StatsInventoryValuationSnapshot().apply {
            warehouseCode = "WH-1"
            skuCode = "SKU-1"
            onHandQty = 18
            lastLedgerSeq = 10L
            projectionEpoch = 2L
        }

        assertNotNull(repo.saveIfNewer(s10))
        assertNull(repo.saveIfNewer(stale5))
        assertEquals(20, repo.findByWarehouseAndSku("WH-1", "SKU-1")?.onHandQty)
        assertNotNull(repo.saveIfNewer(newerEpoch))
        assertEquals(18, repo.findAll("WH-1").single().onHandQty)
        repo.deleteAll()
        assertEquals(0, repo.findAll().size)
    }
}
