package cc.miaooo.waves.stats.consumer

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.event.InventoryCostChangedPayload
import cc.miaooo.waves.common.event.PlatformOrderItemPayload
import cc.miaooo.waves.common.event.PlatformOrderPayload
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.stats.cache.StatsReadCache
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.fact.StatsFactCodec
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.projection.BatchApplyResult
import cc.miaooo.waves.stats.projection.StatsProjectionEngine
import cc.miaooo.waves.stats.projection.StatsProjectionWriteLock
import cc.miaooo.waves.stats.repository.StatsDailyOverviewRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailyShopSalesRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsDailySkuSalesRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsFactJournalRepository
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsInventoryValuationRepository
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import cc.miaooo.waves.stats.translator.FulfillmentStatsTranslator
import cc.miaooo.waves.stats.translator.InventoryCostStatsTranslator
import cc.miaooo.waves.stats.translator.OrderStatsEventTranslator
import cc.miaooo.waves.stats.translator.SettlementStatsTranslator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.kafka.listener.CommonErrorHandler
import java.math.BigDecimal
import java.time.LocalDateTime

class StatsEventConsumerTest {

    private val projectionEngine = mock(StatsProjectionEngine::class.java)
    private val projectionWriteLock = StatsProjectionWriteLock()
    private val consumer = StatsEventConsumer(
        orderTranslator = OrderStatsEventTranslator(),
        inventoryCostTranslator = InventoryCostStatsTranslator(),
        settlementTranslator = SettlementStatsTranslator(),
        fulfillmentTranslator = FulfillmentStatsTranslator(),
        projectionEngine = projectionEngine,
        projectionWriteLock = projectionWriteLock,
    )

    @Test
    fun `listens to exact 9 topics and explicitly excludes PurchaseCostAdjusted`() {
        val topics = StatsEventConsumer::class.java.declaredMethods
            .mapNotNull { it.getAnnotation(KafkaListener::class.java) }
            .flatMap { it.topics.toList() }
            .toSet()

        val expected = setOf(
            "PlatformOrderReceived",
            "SalesOrderReceivableRequested",
            "InventoryCostChanged",
            "PurchaseInboundSettlementRequested",
            "PurchaseReturnSettlementRequested",
            "SettlementAdjustmentRequested",
            "ShipmentFreightSettlementRequested",
            "ShipmentCompleted",
            "TransferCompleted",
        )
        assertEquals(expected, topics)
        assertFalse(topics.contains("PurchaseCostAdjusted"))
    }

    @Test
    fun `forwards all 9 batch listener handlers to projectionEngine applyBatch`() {
        fun item(src: SettlementSourceType, code: String) = SettlementItemPayload(
            itemCode = code,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            sourceType = src,
            sourceCode = "SRC-1",
            amount = BigDecimal("10.00"),
            amountBase = BigDecimal("10.00"),
        )

        `when`(projectionEngine.applyBatch(org.mockito.ArgumentMatchers.anyList()))
            .thenReturn(BatchApplyResult(1, 1, 0))

        consumer.onPlatformOrders(
            listOf(
                PlatformOrderReceived(
                    "PO-1",
                    PlatformOrderPayload("SO-1", "PO-1", SalesPlatform.AMAZON, listOf(PlatformOrderItemPayload("PSKU-1", 1, BigDecimal.TEN)), LocalDateTime.now(), "AMZ-1"),
                ),
            ),
        )
        consumer.onSalesOrderReceivables(listOf(SalesOrderReceivableRequested("SO-1", item(SettlementSourceType.SALES_ORDER, "SI-1"))))
        consumer.onInventoryCostChanged(
            listOf(
                InventoryCostChanged(
                    "WH-1:SKU-1",
                    InventoryCostChangedPayload("WH-1", "SKU-1", "L1", 1L, CostLedgerEntryType.SALES_OUTBOUND, 9, BigDecimal("90"), BigDecimal("10"), 1L, 1L, -1, BigDecimal("-10")),
                ),
            ),
        )
        consumer.onPurchaseInboundSettlements(listOf(PurchaseInboundSettlementRequested("RO-1", item(SettlementSourceType.PURCHASE_INBOUND, "SI-2"))))
        consumer.onPurchaseReturnSettlements(listOf(PurchaseReturnSettlementRequested("PR-1", item(SettlementSourceType.PURCHASE_RETURN, "SI-3"))))
        consumer.onSettlementAdjustments(listOf(SettlementAdjustmentRequested("PA-1", item(SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT, "SI-4"))))
        consumer.onShipmentFreightSettlements(listOf(ShipmentFreightSettlementRequested("MPS-1", item(SettlementSourceType.SHIPMENT_FREIGHT, "SI-5"))))
        consumer.onShipmentsCompleted(listOf(ShipmentCompleted("MPS-1", ShipmentCompletedPayload("MPS-1", "WH-2", emptyList()))))
        consumer.onTransfersCompleted(listOf(TransferCompleted("TO-1", TransferCompletedPayload("TO-1", "WH-1", "WH-2", listOf(TransferItemSnapshot("SKU-1", 3))))))
        // 空批安全跳过
        consumer.onTransfersCompleted(emptyList())

        verify(projectionEngine, org.mockito.Mockito.times(9))
            .applyBatch(org.mockito.ArgumentMatchers.anyList())
    }

    @Test
    fun `persists valid prefix facts and throws BatchListenerFailedException with exact poison index`() {
        val valid = PlatformOrderReceived(
            "PO-1",
            PlatformOrderPayload("SO-1", "PO-1", SalesPlatform.AMAZON, listOf(PlatformOrderItemPayload("PSKU-1", 2, BigDecimal.TEN)), LocalDateTime.now(), "AMZ-1"),
        )
        val poison = PlatformOrderReceived(
            "PO-BAD",
            PlatformOrderPayload("SO-BAD", "PO-BAD", SalesPlatform.AMAZON, emptyList(), LocalDateTime.now(), "   "),
        )
        val trailing = PlatformOrderReceived(
            "PO-3",
            PlatformOrderPayload("SO-3", "PO-3", SalesPlatform.AMAZON, emptyList(), LocalDateTime.now(), "AMZ-1"),
        )

        val ex = assertThrows(BatchListenerFailedException::class.java) {
            consumer.onPlatformOrders(listOf(valid, poison, trailing))
        }
        assertEquals(1, ex.index)

        @Suppress("UNCHECKED_CAST")
        val captor = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<StatsFactEvent>>
        verify(projectionEngine).applyBatch(captor.capture() ?: emptyList())
        assertEquals(1, captor.value.size)
        assertEquals(valid.eventId, captor.value.single().eventId)
    }

    @Test
    fun `kafka config builds batch container factory with idleBetweenPolls and error handler`() {
        val config = StatsKafkaConfig()
        assertEquals("Asia/Shanghai", config.statsClock().zone.id)

        @Suppress("UNCHECKED_CAST")
        val consumerFactory = mock(ConsumerFactory::class.java) as ConsumerFactory<Any, Any>
        val errorHandler = mock(CommonErrorHandler::class.java)
        @Suppress("UNCHECKED_CAST")
        val provider = mock(ObjectProvider::class.java) as ObjectProvider<CommonErrorHandler>
        `when`(provider.ifAvailable).thenReturn(errorHandler)

        val factory = config.statsBatchKafkaListenerContainerFactory(consumerFactory, provider, 300L)
        assertTrue(factory.isBatchListener)
        assertEquals(300L, factory.containerProperties.idleBetweenPolls)
    }

    @Test
    fun `serializes concurrent kafka batches on same statDate without lost updates`() {
        val clock = Clock.systemDefaultZone()
        val today = LocalDate.now(clock)
        val codec = StatsFactCodec(jacksonObjectMapper().findAndRegisterModules())

        // 模拟 PostgreSQL READ COMMITTED 下 read-modify-write 交错窗口：若无写互斥锁，并发覆盖必然丢失更新
        val snapshotStore = HashMap<LocalDate, StatsDailyOverview>()
        val overviewRepo = object : StatsDailyOverviewRepository {
            override fun findByDate(statDate: LocalDate): StatsDailyOverview? =
                snapshotStore[statDate]?.let { copyOverview(it) }

            override fun findByDateRange(fromDate: LocalDate, toDate: LocalDate): List<StatsDailyOverview> =
                snapshotStore.values.filter { !it.statDate.isBefore(fromDate) && !it.statDate.isAfter(toDate) }

            override fun save(entry: StatsDailyOverview): StatsDailyOverview {
                Thread.sleep(15)
                val saved = copyOverview(entry)
                snapshotStore[entry.statDate] = saved
                return copyOverview(saved)
            }

            override fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate) {
                snapshotStore.entries.removeIf { !it.key.isBefore(fromDate) && !it.key.isAfter(toDate) }
            }

            override fun deleteAll() {
                snapshotStore.clear()
            }
        }
        snapshotStore[today] = StatsDailyOverview().apply {
            statDate = today
            receivableBase = BigDecimal("2000.0000")
        }

        val engine = StatsProjectionEngine(
            factJournalRepository = InMemoryStatsFactJournalRepository(),
            overviewRepository = overviewRepo,
            shopSalesRepository = InMemoryStatsDailyShopSalesRepository(),
            skuSalesRepository = InMemoryStatsDailySkuSalesRepository(),
            inventoryValuationRepository = InMemoryStatsInventoryValuationRepository(),
            factCodec = codec,
            readCache = mock(StatsReadCache::class.java),
            clock = clock,
        )
        val concurrentConsumer = StatsEventConsumer(
            orderTranslator = OrderStatsEventTranslator(),
            inventoryCostTranslator = InventoryCostStatsTranslator(),
            settlementTranslator = SettlementStatsTranslator(),
            fulfillmentTranslator = FulfillmentStatsTranslator(),
            projectionEngine = engine,
            projectionWriteLock = StatsProjectionWriteLock(),
        )

        val rounds = 5
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val f1 = pool.submit {
                start.await()
                repeat(rounds) { i ->
                    concurrentConsumer.onSalesOrderReceivables(
                        listOf(
                            SalesOrderReceivableRequested(
                                "SO-$i",
                                SettlementItemPayload(
                                    itemCode = "SI-SO-$i",
                                    direction = SettlementDirection.RECEIVABLE,
                                    counterpartyType = CounterpartyType.CUSTOMER,
                                    counterpartyCode = "CUST-$i",
                                    sourceType = SettlementSourceType.SALES_ORDER,
                                    sourceCode = "SO-$i",
                                    amount = BigDecimal("480.00"),
                                    amountBase = BigDecimal("480.00"),
                                ),
                            ),
                        ),
                    )
                }
            }
            val f2 = pool.submit {
                start.await()
                repeat(rounds) { i ->
                    concurrentConsumer.onInventoryCostChanged(
                        listOf(
                            InventoryCostChanged(
                                "WH-1:SKU-1",
                                InventoryCostChangedPayload(
                                    "WH-1", "SKU-1", "CL-$i", i.toLong() + 1L,
                                    CostLedgerEntryType.SALES_OUTBOUND,
                                    10 - i, BigDecimal("400"), BigDecimal("40"),
                                    1L, i.toLong() + 1L, -4, BigDecimal("-160.00"),
                                ),
                            ),
                        ),
                    )
                }
            }
            start.countDown()
            f1.get(15, TimeUnit.SECONDS)
            f2.get(15, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }

        val finalOverview = snapshotStore[today]!!
        assertEquals(0, BigDecimal("4400.0000").compareTo(finalOverview.receivableBase))
        assertEquals(0, BigDecimal("800.0000").compareTo(finalOverview.cogsBase))
    }

    private fun copyOverview(src: StatsDailyOverview): StatsDailyOverview = StatsDailyOverview().apply {
        statDate = src.statDate
        orderCount = src.orderCount
        orderUnits = src.orderUnits
        gmvEstimateBase = src.gmvEstimateBase
        receivableBase = src.receivableBase
        cogsBase = src.cogsBase
        freightBase = src.freightBase
        purchaseInBase = src.purchaseInBase
        purchaseReturnBase = src.purchaseReturnBase
        extraCostBase = src.extraCostBase
        priceAdjustBase = src.priceAdjustBase
        costAdjustBase = src.costAdjustBase
        shipmentsCompletedCount = src.shipmentsCompletedCount
        transfersCompletedCount = src.transfersCompletedCount
        transferItemsQty = src.transferItemsQty
        updatedAt = src.updatedAt
    }
}
