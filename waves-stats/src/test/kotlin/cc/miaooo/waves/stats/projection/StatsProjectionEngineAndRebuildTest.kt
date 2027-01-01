package cc.miaooo.waves.stats.projection

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.cache.StatsReadCache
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
import cc.miaooo.waves.stats.fact.SalesOrderItemFact
import cc.miaooo.waves.stats.fact.StatsFactCodec
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.repository.StatsDailyOverviewRepository
import cc.miaooo.waves.stats.repository.StatsInventoryValuationRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailyOverviewRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailyShopSalesRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailySkuSalesRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsFactJournalRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsInventoryValuationRepository
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.any
import org.mockito.Mockito.`when`
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class StatsProjectionEngineAndRebuildTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 19)
    private val yesterday = today.minusDays(1)
    private val fixedClock = Clock.fixed(Instant.parse("2026-12-19T04:00:00Z"), zone)
    private val codec = StatsFactCodec(jacksonObjectMapper().findAndRegisterModules())

    private class Harness(clock: Clock, codec: StatsFactCodec) {
        val journal = InMemoryStatsFactJournalRepository()
        val overview = spy(InMemoryStatsDailyOverviewRepository())
        val shop = InMemoryStatsDailyShopSalesRepository()
        val sku = InMemoryStatsDailySkuSalesRepository()
        val inventory = spy(InMemoryStatsInventoryValuationRepository())
        val cache = mock(StatsReadCache::class.java)
        val writeLock = StatsProjectionWriteLock()
        val engine = StatsProjectionEngine(journal, overview, shop, sku, inventory, codec, cache, clock)
        val rebuild = StatsRebuildService(journal, codec, engine, writeLock, cache)
    }

    private fun sampleFactsForDate(date: LocalDate, prefix: String): List<StatsFactEvent> {
        val ts = date.atTime(10, 0)
        return listOf(
            // 使用相同 SKU 字符串 "SHARED-KEY" 严格验证 PLATFORM_SKU 与 SKU 分维度存储不混键
            SalesOrderFact(
                eventId = "$prefix-so",
                sourceTopic = "PlatformOrderReceived",
                aggregateId = "$prefix-PO",
                occurredAt = ts,
                statDate = date,
                salesOrderCode = "$prefix-SO",
                platformOrderNo = "$prefix-PO",
                salesPlatform = "AMAZON",
                shopCode = "AMZ-1",
                items = listOf(SalesOrderItemFact("SHARED-KEY", 3, BigDecimal("50.0000"), BigDecimal("150.0000"))),
            ),
            RevenueRecognizedFact(
                eventId = "$prefix-rev",
                sourceTopic = "SalesOrderReceivableRequested",
                aggregateId = "$prefix-SO",
                occurredAt = ts,
                statDate = date,
                sourceCode = "$prefix-SO",
                itemCode = "$prefix-SI-REC",
                counterpartyCode = "CUST-1",
                amountBase = BigDecimal("140.0000"),
                currencyCode = "CNY",
                taxAmountBase = BigDecimal("0.0000"),
            ),
            CostMovementFact(
                eventId = "$prefix-cogs",
                sourceTopic = "InventoryCostChanged",
                aggregateId = "WH-1:SHARED-KEY",
                occurredAt = ts,
                statDate = date,
                warehouseCode = "WH-1",
                skuCode = "SHARED-KEY",
                ledgerCode = "$prefix-CL-1",
                ledgerSeq = 10L,
                entryType = "SALES_OUTBOUND",
                category = CostMovementCategory.COGS,
                qtyDelta = -3,
                costDeltaBase = BigDecimal("-60.0000"),
                snapshotAfter = InventorySnapshotAfter(7, BigDecimal("140.0000"), BigDecimal("20.000000"), 10L, 1L, 10L),
            ),
            CostMovementFact(
                eventId = "$prefix-adj",
                sourceTopic = "InventoryCostChanged",
                aggregateId = "WH-1:SHARED-KEY",
                occurredAt = ts,
                statDate = date,
                warehouseCode = "WH-1",
                skuCode = "SHARED-KEY",
                ledgerCode = "$prefix-CL-2",
                ledgerSeq = 11L,
                entryType = "BLUE_SUPPLEMENT",
                category = CostMovementCategory.ADJUSTMENT,
                qtyDelta = 0,
                costDeltaBase = BigDecimal("14.0000"),
                snapshotAfter = InventorySnapshotAfter(7, BigDecimal("154.0000"), BigDecimal("22.000000"), 11L, 1L, 11L),
            ),
            CostMovementFact(
                eventId = "$prefix-pin-cost",
                sourceTopic = "InventoryCostChanged",
                aggregateId = "WH-1:SKU-OTHER",
                occurredAt = ts,
                statDate = date,
                warehouseCode = "WH-1",
                skuCode = "SKU-OTHER",
                ledgerCode = "$prefix-CL-3",
                ledgerSeq = 1L,
                entryType = "PURCHASE_INBOUND",
                category = CostMovementCategory.PURCHASE_IN,
                qtyDelta = 5,
                costDeltaBase = BigDecimal("999.0000"),
                snapshotAfter = InventorySnapshotAfter(5, BigDecimal("999.0000"), BigDecimal("199.800000"), 1L, 1L, 1L),
            ),
            ProcurementFact(
                eventId = "$prefix-pin",
                sourceTopic = "PurchaseInboundSettlementRequested",
                aggregateId = "$prefix-RO",
                occurredAt = ts,
                statDate = date,
                supplierCode = "SUP-1",
                sourceCode = "$prefix-RO",
                itemCode = "$prefix-SI-PI",
                procurementType = ProcurementFactType.INBOUND,
                amountBase = BigDecimal("300.0000"),
            ),
            ProcurementFact(
                eventId = "$prefix-pret",
                sourceTopic = "PurchaseReturnSettlementRequested",
                aggregateId = "$prefix-PR",
                occurredAt = ts,
                statDate = date,
                supplierCode = "SUP-1",
                sourceCode = "$prefix-PR",
                itemCode = "$prefix-SI-PR",
                procurementType = ProcurementFactType.RETURN,
                amountBase = BigDecimal("-50.0000"),
            ),
            ProcurementFact(
                eventId = "$prefix-extra",
                sourceTopic = "SettlementAdjustmentRequested",
                aggregateId = "$prefix-EX",
                occurredAt = ts,
                statDate = date,
                supplierCode = "SUP-1",
                sourceCode = "$prefix-EX",
                itemCode = "$prefix-SI-EX",
                procurementType = ProcurementFactType.EXTRA_COST,
                amountBase = BigDecimal("12.0000"),
            ),
            ProcurementFact(
                eventId = "$prefix-padj",
                sourceTopic = "SettlementAdjustmentRequested",
                aggregateId = "$prefix-PA",
                occurredAt = ts,
                statDate = date,
                supplierCode = "SUP-1",
                sourceCode = "$prefix-PA",
                itemCode = "$prefix-SI-PA",
                procurementType = ProcurementFactType.PRICE_ADJUST,
                amountBase = BigDecimal("-8.0000"),
            ),
            FreightExpenseFact(
                eventId = "$prefix-fr",
                sourceTopic = "ShipmentFreightSettlementRequested",
                aggregateId = "$prefix-MPS",
                occurredAt = ts,
                statDate = date,
                carrierCode = "CAR-1",
                sourceCode = "$prefix-MPS",
                itemCode = "$prefix-SI-FR",
                amountBase = BigDecimal("20.0000"),
                currencyCode = "CNY",
            ),
            FulfillmentMilestoneFact(
                eventId = "$prefix-ship",
                sourceTopic = "ShipmentCompleted",
                aggregateId = "$prefix-MPS",
                occurredAt = ts,
                statDate = date,
                milestoneType = FulfillmentMilestoneType.SHIPMENT_COMPLETED,
                referenceCode = "$prefix-MPS",
                destinationWarehouseCode = "WH-2",
                itemsQty = 10,
                // 头程运费不应重复计入 freightBase
                headFreightBase = BigDecimal("88.0000"),
            ),
            FulfillmentMilestoneFact(
                eventId = "$prefix-tr",
                sourceTopic = "TransferCompleted",
                aggregateId = "$prefix-TO",
                occurredAt = ts,
                statDate = date,
                milestoneType = FulfillmentMilestoneType.TRANSFER_COMPLETED,
                referenceCode = "$prefix-TO",
                destinationWarehouseCode = "WH-2",
                itemsQty = 25,
            ),
        )
    }

    @Test
    fun `projects all fact types accurately, isolates SKU dimensions, and avoids double-counting`() {
        val h = Harness(fixedClock, codec)
        val facts = sampleFactsForDate(today, "t1")
        val res = h.engine.applyBatch(facts)
        assertEquals(facts.size, res.applied)
        assertEquals(0, res.skippedDuplicates)

        val ov = h.overview.findByDate(today)!!
        assertEquals(1, ov.orderCount)
        assertEquals(3, ov.orderUnits)
        assertEquals(BigDecimal("150.0000"), ov.gmvEstimateBase)
        assertEquals(BigDecimal("140.0000"), ov.receivableBase)
        assertEquals(BigDecimal("60.0000"), ov.cogsBase)
        assertEquals(BigDecimal("20.0000"), ov.freightBase)
        assertEquals(BigDecimal("300.0000"), ov.purchaseInBase)
        assertEquals(BigDecimal("50.0000"), ov.purchaseReturnBase)
        assertEquals(BigDecimal("12.0000"), ov.extraCostBase)
        assertEquals(BigDecimal("-8.0000"), ov.priceAdjustBase)
        assertEquals(BigDecimal("14.0000"), ov.costAdjustBase)
        assertEquals(1, ov.shipmentsCompletedCount)
        assertEquals(1, ov.transfersCompletedCount)
        assertEquals(25, ov.transferItemsQty)

        // PLATFORM_SKU 与 SKU 严格隔离
        val pSku = h.sku.findByKey(today, SkuDimensionType.PLATFORM_SKU, "SHARED-KEY")!!
        val wacSku = h.sku.findByKey(today, SkuDimensionType.SKU, "SHARED-KEY")!!
        assertEquals(BigDecimal("150.0000"), pSku.revenueBase)
        assertEquals(BigDecimal("0.0000"), pSku.cogsBase)
        assertEquals(BigDecimal("0.0000"), wacSku.revenueBase)
        assertEquals(BigDecimal("60.0000"), wacSku.cogsBase)
        assertEquals(BigDecimal("14.0000"), wacSku.adjustBase)
        assertEquals(3, wacSku.salesQty)

        // 当日事实不触发版本化缓存全量失效
        verify(h.cache, never()).bumpVersion()

        // 幂等重投跳过
        assertFalse(h.engine.apply(facts.first()))
        assertEquals(1, h.overview.findByDate(today)!!.orderCount)
    }

    @Test
    fun `coalesces same-day facts into a single upsert and keeps only highest ledgerSeq snapshot`() {
        val h = Harness(fixedClock, codec)
        val ts = today.atTime(12, 0)
        val batch = listOf(
            RevenueRecognizedFact("r1", sourceTopic = "SalesOrderReceivableRequested", aggregateId = "SO-1", occurredAt = ts, statDate = today, sourceCode = "SO-1", itemCode = "I1", counterpartyCode = "C1", amountBase = BigDecimal("10.0000"), currencyCode = "CNY", taxAmountBase = BigDecimal.ZERO),
            RevenueRecognizedFact("r2", sourceTopic = "SalesOrderReceivableRequested", aggregateId = "SO-2", occurredAt = ts, statDate = today, sourceCode = "SO-2", itemCode = "I2", counterpartyCode = "C1", amountBase = BigDecimal("20.0000"), currencyCode = "CNY", taxAmountBase = BigDecimal.ZERO),
            // 批内重复 r1 必须被去重
            RevenueRecognizedFact("r1", sourceTopic = "SalesOrderReceivableRequested", aggregateId = "SO-1", occurredAt = ts, statDate = today, sourceCode = "SO-1", itemCode = "I1", counterpartyCode = "C1", amountBase = BigDecimal("10.0000"), currencyCode = "CNY", taxAmountBase = BigDecimal.ZERO),
            // 乱序 3 条同 (WH-1, SKU-1) 成本快照：seq 20, 12, 18 -> 仅保留 seq 20 落库一次
            CostMovementFact("c20", sourceTopic = "InventoryCostChanged", aggregateId = "WH-1:SKU-1", occurredAt = ts, statDate = today, warehouseCode = "WH-1", skuCode = "SKU-1", ledgerCode = "L20", ledgerSeq = 20L, entryType = "SALES_OUTBOUND", category = CostMovementCategory.COGS, qtyDelta = -1, costDeltaBase = BigDecimal("-10.0000"), snapshotAfter = InventorySnapshotAfter(8, BigDecimal("80.0000"), BigDecimal("10.000000"), 20L, 1L, 20L)),
            CostMovementFact("c12", sourceTopic = "InventoryCostChanged", aggregateId = "WH-1:SKU-1", occurredAt = ts, statDate = today, warehouseCode = "WH-1", skuCode = "SKU-1", ledgerCode = "L12", ledgerSeq = 12L, entryType = "SALES_OUTBOUND", category = CostMovementCategory.COGS, qtyDelta = -1, costDeltaBase = BigDecimal("-10.0000"), snapshotAfter = InventorySnapshotAfter(10, BigDecimal("100.0000"), BigDecimal("10.000000"), 12L, 1L, 12L)),
            CostMovementFact("c18", sourceTopic = "InventoryCostChanged", aggregateId = "WH-1:SKU-1", occurredAt = ts, statDate = today, warehouseCode = "WH-1", skuCode = "SKU-1", ledgerCode = "L18", ledgerSeq = 18L, entryType = "SALES_OUTBOUND", category = CostMovementCategory.COGS, qtyDelta = -1, costDeltaBase = BigDecimal("-10.0000"), snapshotAfter = InventorySnapshotAfter(9, BigDecimal("90.0000"), BigDecimal("10.000000"), 18L, 1L, 18L)),
        )

        val result = h.engine.applyBatch(batch)
        assertEquals(6, result.received)
        assertEquals(5, result.applied)
        assertEquals(1, result.skippedDuplicates)

        verify(h.overview, times(1)).save(any<cc.miaooo.waves.stats.entity.StatsDailyOverview>() ?: cc.miaooo.waves.stats.entity.StatsDailyOverview())
        verify(h.inventory, times(1)).saveIfNewer(any<cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot>() ?: cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot())

        assertEquals(BigDecimal("30.0000"), h.overview.findByDate(today)!!.receivableBase)
        assertEquals(BigDecimal("30.0000"), h.overview.findByDate(today)!!.cogsBase)
        assertEquals(20L, h.inventory.findByWarehouseAndSku("WH-1", "SKU-1")!!.lastLedgerSeq)

        // 跨批迟到低 ledgerSeq 绝不覆盖既有快照
        val stale = CostMovementFact("c5", sourceTopic = "InventoryCostChanged", aggregateId = "WH-1:SKU-1", occurredAt = ts, statDate = today, warehouseCode = "WH-1", skuCode = "SKU-1", ledgerCode = "L5", ledgerSeq = 5L, entryType = "SALES_OUTBOUND", category = CostMovementCategory.COGS, qtyDelta = -1, costDeltaBase = BigDecimal("-5.0000"), snapshotAfter = InventorySnapshotAfter(99, BigDecimal("990.0000"), BigDecimal("10.000000"), 5L, 1L, 5L))
        assertTrue(h.engine.apply(stale))
        assertEquals(20L, h.inventory.findByWarehouseAndSku("WH-1", "SKU-1")!!.lastLedgerSeq)
        assertEquals(8, h.inventory.findByWarehouseAndSku("WH-1", "SKU-1")!!.onHandQty)
    }

    @Test
    fun `historical event bumps cache version and rebuild matches incremental projection identically`() {
        val h = Harness(fixedClock, codec)
        h.engine.applyBatch(sampleFactsForDate(yesterday, "d1"))
        verify(h.cache, times(1)).bumpVersion()
        h.engine.applyBatch(sampleFactsForDate(today, "d2"))

        val beforeOvY = h.overview.findByDate(yesterday)!!.gmvEstimateBase
        val beforeOvT = h.overview.findByDate(today)!!.receivableBase
        val beforeShopY = h.shop.findByKey(yesterday, "AMAZON", "AMZ-1")!!.gmvEstimateBase
        val beforeSkuY = h.sku.findByKey(yesterday, SkuDimensionType.SKU, "SHARED-KEY")!!.cogsBase
        val beforeInv = h.inventory.findByWarehouseAndSku("WH-1", "SHARED-KEY")!!.totalCostBase

        // 全量重放后 4 张宽表完全一致
        val fullRes = h.rebuild.rebuild()
        assertTrue(fullRes.fullRebuild)
        assertEquals(24, fullRes.replayedFacts)
        assertEquals(beforeOvY, h.overview.findByDate(yesterday)!!.gmvEstimateBase)
        assertEquals(beforeOvT, h.overview.findByDate(today)!!.receivableBase)
        assertEquals(beforeShopY, h.shop.findByKey(yesterday, "AMAZON", "AMZ-1")!!.gmvEstimateBase)
        assertEquals(beforeSkuY, h.sku.findByKey(yesterday, SkuDimensionType.SKU, "SHARED-KEY")!!.cogsBase)
        assertEquals(beforeInv, h.inventory.findByWarehouseAndSku("WH-1", "SHARED-KEY")!!.totalCostBase)

        // 区间重放仅重建 yesterday，不破坏 today 与存货快照
        val rangeRes = h.rebuild.rebuild(yesterday, yesterday)
        assertFalse(rangeRes.fullRebuild)
        assertEquals(12, rangeRes.replayedFacts)
        assertEquals(beforeOvY, h.overview.findByDate(yesterday)!!.gmvEstimateBase)
        assertEquals(beforeOvT, h.overview.findByDate(today)!!.receivableBase)
        assertNotNull(h.inventory.findByWarehouseAndSku("WH-1", "SHARED-KEY"))
        verify(h.cache, times(3)).bumpVersion()

        // 空批不写库
        assertEquals(0, h.engine.applyBatch(emptyList()).received)
    }

    @Test
    fun `rebuild validates date range and rejects concurrent execution with 9202`() {
        val h = Harness(fixedClock, codec)

        // 仅传单边日期 / 倒挂 / 跨度 > 366 天
        assertEquals(
            BusinessException.STATS_INVALID_DATE_RANGE,
            assertThrows(BusinessException::class.java) { h.rebuild.rebuild(today, null) }.code,
        )
        assertEquals(
            BusinessException.STATS_INVALID_DATE_RANGE,
            assertThrows(BusinessException::class.java) { h.rebuild.rebuild(today, yesterday) }.code,
        )
        assertEquals(
            BusinessException.STATS_INVALID_DATE_RANGE,
            assertThrows(BusinessException::class.java) { h.rebuild.rebuild(today.minusDays(400), today) }.code,
        )

        // 模拟并发重放互斥锁
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slowEngine = mock(StatsProjectionEngine::class.java)
        `when`(slowEngine.replaceProjectedTables(null, null, emptyList())).thenAnswer {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            0
        }
        val concurrentService = StatsRebuildService(h.journal, codec, slowEngine, StatsProjectionWriteLock(), h.cache)
        val pool = Executors.newSingleThreadExecutor()
        try {
            val future = pool.submit<StatsRebuildResult> { concurrentService.rebuild() }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val ex = assertThrows(BusinessException::class.java) { concurrentService.rebuild() }
            assertEquals(BusinessException.STATS_REBUILD_IN_PROGRESS, ex.code)
            release.countDown()
            assertEquals(0, future.get(5, TimeUnit.SECONDS).replayedFacts)
        } finally {
            pool.shutdownNow()
        }
        assertNull(h.overview.findByDate(LocalDate.of(2020, 1, 1)))
    }
}
