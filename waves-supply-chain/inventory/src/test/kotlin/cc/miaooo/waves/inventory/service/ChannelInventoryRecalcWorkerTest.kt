package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import cc.miaooo.waves.inventory.dto.ChannelReconcileRequest
import cc.miaooo.waves.inventory.dto.ChannelReconcileResponse
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpdateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpsertShopInventoryRuleRequest
import cc.miaooo.waves.inventory.dto.UpsertShopSkuInventoryRuleRequest
import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.entity.RecalcQueueStatus
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.entity.Warehouse
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryLogicalInventoryFlowRepository
import cc.miaooo.waves.inventory.repository.InMemoryLogicalInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemorySellableInventorySnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemorySellableRecalcQueueRepository
import cc.miaooo.waves.inventory.repository.InMemoryShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.InMemoryShopSkuInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ChannelInventoryRecalcWorkerTest {

    private class RecordingPublisher(override val isTransactional: Boolean) : EventPublisher {
        val events = mutableListOf<DomainEvent<*, *>>()
        override fun publish(event: DomainEvent<*, *>) {
            events.add(event)
        }
    }

    private class MutableClock(private var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = current
        fun advanceSeconds(seconds: Long) {
            current = current.plusSeconds(seconds)
        }
    }

    private lateinit var clock: MutableClock
    private lateinit var properties: ChannelInventoryProperties
    private lateinit var queueRepo: InMemorySellableRecalcQueueRepository
    private lateinit var inventoryRepo: InMemoryInventoryRepository
    private lateinit var warehouseRepo: InMemoryWarehouseRepository
    private lateinit var shopRuleRepo: InMemoryShopInventoryRuleRepository
    private lateinit var skuRuleRepo: InMemoryShopSkuInventoryRuleRepository
    private lateinit var logicalRepo: InMemoryLogicalInventoryRepository
    private lateinit var flowRepo: InMemoryLogicalInventoryFlowRepository
    private lateinit var snapshotRepo: InMemorySellableInventorySnapshotRepository
    private lateinit var goodsFeignClient: GoodsFeignClient
    private lateinit var publisher: RecordingPublisher
    private lateinit var meterRegistry: SimpleMeterRegistry
    private var activeShops: Set<String>? = null
    private lateinit var worker: ChannelInventoryRecalcWorker
    private lateinit var trigger: ChannelRecalcTrigger

    @BeforeEach
    fun setUp() {
        clock = MutableClock(Instant.parse("2026-12-07T10:00:00Z"))
        properties = ChannelInventoryProperties(
            debounceMs = 2000L,
            maxWaitMs = 10000L,
            workerBatchSize = 50,
            workerEnabled = true,
            zeroOnOffSale = false,
            reconcile = ChannelInventoryProperties.ReconcileProperties(enabled = true),
        )
        queueRepo = InMemorySellableRecalcQueueRepository()
        inventoryRepo = InMemoryInventoryRepository()
        warehouseRepo = InMemoryWarehouseRepository()
        shopRuleRepo = InMemoryShopInventoryRuleRepository()
        skuRuleRepo = InMemoryShopSkuInventoryRuleRepository()
        logicalRepo = InMemoryLogicalInventoryRepository()
        flowRepo = InMemoryLogicalInventoryFlowRepository()
        snapshotRepo = InMemorySellableInventorySnapshotRepository()
        goodsFeignClient = Mockito.mock(GoodsFeignClient::class.java)
        publisher = RecordingPublisher(isTransactional = true)
        meterRegistry = SimpleMeterRegistry()
        activeShops = null

        val scopeResolver = WarehouseScopeResolver()
        val centralService = CentralInventoryService(inventoryRepo, warehouseRepo, scopeResolver)
        val skuRuleService = ShopSkuInventoryRuleService(skuRuleRepo, shopRuleRepo)

        worker = ChannelInventoryRecalcWorker(
            properties = properties,
            queueRepository = queueRepo,
            inventoryRepository = inventoryRepo,
            warehouseRepository = warehouseRepo,
            shopInventoryRuleRepository = shopRuleRepo,
            shopSkuInventoryRuleRepository = skuRuleRepo,
            logicalInventoryRepository = logicalRepo,
            logicalInventoryFlowRepository = flowRepo,
            snapshotRepository = snapshotRepo,
            goodsFeignClient = goodsFeignClient,
            activeShopProvider = object : ActiveShopProvider {
                override fun getActiveShopCodes(): Set<String>? = activeShops
            },
            warehouseScopeResolver = scopeResolver,
            centralInventoryService = centralService,
            shopSkuInventoryRuleService = skuRuleService,
            logicalInventoryAllocator = LogicalInventoryAllocator(),
            sellableQtyStrategy = DirectSkuSellableQtyStrategy(),
            eventPublisher = publisher,
            transactionTemplate = null,
            meterRegistry = meterRegistry,
            clock = clock,
        )

        trigger = ChannelRecalcTrigger(
            queueRepository = queueRepo,
            inventoryRepository = inventoryRepo,
            logicalInventoryRepository = logicalRepo,
            skuRuleRepository = skuRuleRepo,
            snapshotRepository = snapshotRepo,
            properties = properties,
            clock = clock,
        )

        warehouseRepo.save(Warehouse().apply { code = "WH-1"; name = "美西仓"; regionCode = "NA"; status = 1 })
        inventoryRepo.save(Inventory().apply { warehouseCode = "WH-1"; skuCode = "SKU-1"; availableQty = 100 })
        shopRuleRepo.save(
            ShopInventoryRule().apply {
                shopCode = "SHOP-A"
                logicalStockMode = LogicalStockMode.SHARED_POOL
                shareRatio = BigDecimal("0.6000")
                sellableSource = SellableStockSource.LOGICAL
                safetyStock = 5
                reportEnabled = true
            },
        )
        shopRuleRepo.save(
            ShopInventoryRule().apply {
                shopCode = "SHOP-B"
                logicalStockMode = LogicalStockMode.SHARED_POOL
                shareRatio = BigDecimal("0.4000")
                sellableSource = SellableStockSource.LOGICAL
                safetyStock = 2
                reportEnabled = true
            },
        )
    }

    private fun listing(shopCode: String, platformSku: String, skuCode: String = "SKU-1", status: SalesStatus = SalesStatus.ON_SALE) =
        GoodsClientResponse(
            id = 1L,
            shopCode = shopCode,
            platformSku = platformSku,
            salesPlatform = SalesPlatform.AMAZON.name,
            salesStatus = status,
            relatedSkuCode = skuCode,
            name = platformSku,
        )

    @Test
    fun `full queue recalculation, diff pruning, monotonic reportVersion, and forceReport work end to end`() {
        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenReturn(
            ResponseDto.success(
                listOf(
                    listing("SHOP-A", "PSKU-A"),
                    listing("SHOP-B", "PSKU-B"),
                    listing("SHOP-B", "PSKU-DRAFT", status = SalesStatus.DRAFT),
                ),
            ),
        )

        // 1. Enqueue and advance clock past debounceMs
        trigger.enqueueSku("SKU-1", ChannelRecalcTriggerReason.INVENTORY_CHANGED, "IB-1")
        assertEquals(1.0, meterRegistry.get("waves_channel_recalc_queue_pending").gauge().value())
        assertEquals(0, worker.pollAndProcessDueEntries()) // not due yet at t=0

        clock.advanceSeconds(3)
        assertEquals(1, worker.pollAndProcessDueEntries())
        assertEquals(0L, queueRepo.countPending())
        assertEquals(0.0, meterRegistry.get("waves_channel_recalc_queue_pending").gauge().value())

        // Logical allocations: 60 & 40, two flows created
        assertEquals(60, logicalRepo.findByShopCodeAndSkuCode("SHOP-A", "SKU-1")!!.allocatedQty)
        assertEquals(40, logicalRepo.findByShopCodeAndSkuCode("SHOP-B", "SKU-1")!!.allocatedQty)
        assertEquals(2, flowRepo.findAll().size)

        // Snapshots: sellableQty = 55 & 38, version = 1
        val snapA = snapshotRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-A")!!
        val snapB = snapshotRepo.findByShopCodeAndPlatformSku("SHOP-B", "PSKU-B")!!
        assertEquals(55, snapA.sellableQty)
        assertEquals(38, snapB.sellableQty)
        assertEquals(1L, snapA.reportVersion)
        assertEquals(1L, snapB.reportVersion)
        assertNull(snapshotRepo.findByShopCodeAndPlatformSku("SHOP-B", "PSKU-DRAFT"))

        val dispatched1 = publisher.events.filterIsInstance<SellableInventoryReportRequested>()
        assertEquals(2, dispatched1.size)
        assertEquals("SHOP-A:PSKU-A", dispatched1[0].aggregateId)
        assertEquals(55, dispatched1[0].payload.sellableQty)
        assertEquals(1L, dispatched1[0].payload.reportVersion)

        // 2. Unchanged stock + second enqueue -> Diff pruning coalesces zero new events & increments metric
        publisher.events.clear()
        trigger.enqueueSku("SKU-1", ChannelRecalcTriggerReason.GOODS_CHANGED, "G-1")
        clock.advanceSeconds(3)
        assertEquals(1, worker.pollAndProcessDueEntries())
        assertTrue(publisher.events.isEmpty())
        assertEquals(
            2.0,
            meterRegistry.counter("waves_channel_recalc_coalesced_total").count(),
        )

        // 3. Stock rises to 110 -> sellable rises to 61 & 42 -> reportVersion increments to 2
        inventoryRepo.findByKey("WH-1", "SKU-1")!!.availableQty = 110
        trigger.enqueueSku("SKU-1", ChannelRecalcTriggerReason.INVENTORY_CHANGED, "IB-2")
        clock.advanceSeconds(3)
        assertEquals(1, worker.pollAndProcessDueEntries())
        assertEquals(2, publisher.events.size)
        val snapA2 = snapshotRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-A")!!
        assertEquals(61, snapA2.sellableQty)
        assertEquals(2L, snapA2.reportVersion)

        // 4. forceReport = true dispatches version 3 even when sellableQty unchanged
        publisher.events.clear()
        val reconcileResp = worker.reconcile(ChannelReconcileRequest(skuCode = "SKU-1", forceReport = true))
        assertEquals(1, reconcileResp.triggeredSkus)
        assertEquals(1, reconcileResp.recalculatedSkus)
        assertEquals(2, reconcileResp.dispatchedReports)
        assertEquals(3L, snapshotRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-A")!!.reportVersion)
        assertTrue(publisher.events.filterIsInstance<SellableInventoryReportRequested>().all { it.payload.forceReport })

        // Verify Micrometer metrics
        assertEquals(
            4.0,
            meterRegistry.counter("waves_channel_recalc_total", "reason", "INVENTORY_CHANGED", "outcome", "success").count() +
                meterRegistry.counter("waves_channel_recalc_total", "reason", "GOODS_CHANGED", "outcome", "success").count() +
                meterRegistry.counter("waves_channel_recalc_total", "reason", "MANUAL_RECONCILE", "outcome", "success").count(),
        )
        assertEquals(4L, meterRegistry.timer("waves_channel_recalc_duration").count())
    }

    @Test
    fun `concurrent version bump during Feign fetch keeps queue entry PENDING and converges on next tick`() {
        val bumpedOnce = AtomicBoolean(false)
        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenAnswer {
            if (bumpedOnce.compareAndSet(false, true)) {
                // Simulate concurrent stock + event arrival during HTTP call
                inventoryRepo.findByKey("WH-1", "SKU-1")!!.availableQty = 200
                trigger.enqueueSku("SKU-1", ChannelRecalcTriggerReason.INVENTORY_CHANGED, "IB-CONCURRENT", immediate = true)
            }
            ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A")))
        }

        trigger.enqueueSku("SKU-1", ChannelRecalcTriggerReason.INVENTORY_CHANGED, "IB-1", immediate = true)
        assertEquals(1, worker.pollAndProcessDueEntries())

        // Because queue version was bumped from 1 -> 2 during Feign call, completeIfVersionMatches(1) leaves PENDING!
        val entryAfterPass1 = queueRepo.findBySkuCode("SKU-1")!!
        assertEquals(RecalcQueueStatus.PENDING, entryAfterPass1.status)
        assertEquals(2L, entryAfterPass1.version)

        // Second tick processes version 2 cleanly and marks DONE
        assertEquals(1, worker.pollAndProcessDueEntries())
        assertEquals(RecalcQueueStatus.DONE, queueRepo.findBySkuCode("SKU-1")!!.status)
        assertEquals(115, snapshotRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-A")!!.sellableQty) // 60% of 200 - 5
    }

    @Test
    fun `inactive shop exclusion zeroes previous logical inventory and LOGICAL plus DISABLED override downgrades to CENTRAL`() {
        val postCommitPublisher = RecordingPublisher(isTransactional = false)
        val localWorker = ChannelInventoryRecalcWorker(
            properties = properties,
            queueRepository = queueRepo,
            inventoryRepository = inventoryRepo,
            warehouseRepository = warehouseRepo,
            shopInventoryRuleRepository = shopRuleRepo,
            shopSkuInventoryRuleRepository = skuRuleRepo,
            logicalInventoryRepository = logicalRepo,
            logicalInventoryFlowRepository = flowRepo,
            snapshotRepository = snapshotRepo,
            goodsFeignClient = goodsFeignClient,
            activeShopProvider = object : ActiveShopProvider {
                override fun getActiveShopCodes(): Set<String>? = activeShops
            },
            warehouseScopeResolver = WarehouseScopeResolver(),
            centralInventoryService = CentralInventoryService(inventoryRepo, warehouseRepo, WarehouseScopeResolver()),
            shopSkuInventoryRuleService = ShopSkuInventoryRuleService(skuRuleRepo, shopRuleRepo),
            logicalInventoryAllocator = LogicalInventoryAllocator(),
            sellableQtyStrategy = DirectSkuSellableQtyStrategy(),
            eventPublisher = postCommitPublisher,
            transactionTemplate = null,
            meterRegistry = meterRegistry,
            clock = clock,
        )

        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenReturn(
            ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A"), listing("SHOP-B", "PSKU-B"))),
        )

        // Pass 1: both SHOP-A & SHOP-B active
        activeShops = setOf("SHOP-A", "SHOP-B")
        localWorker.recalculateNow("SKU-1")
        assertEquals(60, logicalRepo.findByShopCodeAndSkuCode("SHOP-A", "SKU-1")!!.allocatedQty)
        assertEquals(40, logicalRepo.findByShopCodeAndSkuCode("SHOP-B", "SKU-1")!!.allocatedQty)
        assertEquals(2, postCommitPublisher.events.size)

        // Pass 2: SHOP-B becomes inactive & SHOP-A has SKU-level modeOverride = DISABLED (LOGICAL + DISABLED -> CENTRAL)
        postCommitPublisher.events.clear()
        activeShops = setOf("SHOP-A")
        val skuRuleService = ShopSkuInventoryRuleService(skuRuleRepo, shopRuleRepo, recalcTrigger = trigger)
        skuRuleService.upsert(
            "SHOP-A",
            "SKU-1",
            UpsertShopSkuInventoryRuleRequest(modeOverride = LogicalStockMode.DISABLED, safetyStockOverride = 10),
        )
        assertEquals(ChannelRecalcTriggerReason.SKU_RULE_CHANGED, queueRepo.findBySkuCode("SKU-1")?.reason)

        localWorker.recalculateNow("SKU-1")
        // SHOP-B previous logical allocation=40 must be zeroed out with a negative flow
        assertEquals(0, logicalRepo.findByShopCodeAndSkuCode("SHOP-B", "SKU-1")!!.allocatedQty)
        assertTrue(flowRepo.findAll().any { it.shopCode == "SHOP-B" && it.delta == -40 })

        // SHOP-A snapshot downgraded to CENTRAL (100 - 10 = 90); only SHOP-A emits report (SHOP-B inactive skipped)
        val snapA = snapshotRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-A")!!
        assertEquals(SellableStockSource.CENTRAL, snapA.sellableSource)
        assertEquals(90, snapA.sellableQty)
        assertEquals(1, postCommitPublisher.events.size)
        assertEquals("SHOP-A:PSKU-A", postCommitPublisher.events.single().aggregateId)

        // Delete override triggers SKU_RULE_CHANGED again
        skuRuleService.delete("SHOP-A", "SKU-1")
        assertEquals(RecalcQueueStatus.PENDING, queueRepo.findBySkuCode("SKU-1")!!.status)
    }

    @Test
    fun `zeroOnOffSale controls whether off-sale listings emit zero inventory reports`() {
        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1"))
            .thenReturn(ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A"))))
            .thenReturn(ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A", status = SalesStatus.OFF_SALE))))
            .thenReturn(ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A", status = SalesStatus.OFF_SALE))))

        // Initial ON_SALE -> 55 dispatched
        worker.recalculateNow("SKU-1")
        assertEquals(1, publisher.events.size)

        // Off-sale with zeroOnOffSale = false -> no zero report emitted
        publisher.events.clear()
        worker.recalculateNow("SKU-1")
        assertTrue(publisher.events.isEmpty())
        assertEquals(55, snapshotRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-A")!!.sellableQty)

        // Off-sale with zeroOnOffSale = true -> snapshot zeroed and 0 report emitted
        properties.zeroOnOffSale = true
        worker.recalculateNow("SKU-1")
        assertEquals(1, publisher.events.size)
        val zeroEvent = publisher.events.single() as SellableInventoryReportRequested
        assertEquals(0, zeroEvent.payload.sellableQty)
        assertEquals(2L, zeroEvent.payload.reportVersion)
    }

    @Test
    fun `rule and warehouse services enqueue affected SKUs appropriately`() {
        val ruleService = ShopInventoryRuleService(shopRuleRepo, warehouseRepo, recalcTrigger = trigger)
        val whService = WarehouseService(warehouseRepo, recalcTrigger = trigger)

        ruleService.upsert(
            "SHOP-C",
            UpsertShopInventoryRuleRequest(
                logicalStockMode = LogicalStockMode.SHARED_POOL,
                shareRatio = BigDecimal("0.1000"),
                sellableSource = SellableStockSource.LOGICAL,
                reportEnabled = true,
            ),
        )
        assertEquals(ChannelRecalcTriggerReason.SHOP_RULE_CHANGED, queueRepo.findBySkuCode("SKU-1")?.reason)

        // Complete entry first, then update name only -> should NOT trigger WAREHOUSE_CHANGED
        val entry = queueRepo.findBySkuCode("SKU-1")!!
        assertTrue(queueRepo.completeIfVersionMatches("SKU-1", entry.version, entry.updatedAt))
        whService.updateByCode("WH-1", UpdateWarehouseRequest(name = "美西新名称", regionCode = "NA", status = 1))
        assertEquals(RecalcQueueStatus.DONE, queueRepo.findBySkuCode("SKU-1")?.status)

        // Update warehouse status -> MUST enqueue WAREHOUSE_CHANGED
        whService.updateByCode("WH-1", UpdateWarehouseRequest(name = "美西新名称", regionCode = "NA", status = 0))
        assertEquals(RecalcQueueStatus.PENDING, queueRepo.findBySkuCode("SKU-1")?.status)
        assertEquals(ChannelRecalcTriggerReason.WAREHOUSE_CHANGED, queueRepo.findBySkuCode("SKU-1")?.reason)
    }

    @Test
    fun `reconcile supports shop scope, scheduled reconcile, failure metrics, and rejects concurrent full reconcile with 5043`() {
        val enteredFeign = CountDownLatch(1)
        val releaseFeign = CountDownLatch(1)

        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenAnswer {
            enteredFeign.countDown()
            releaseFeign.await(5, TimeUnit.SECONDS)
            ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A")))
        }
        Mockito.`when`(goodsFeignClient.listGoodsByShop("SHOP-A", null)).thenReturn(
            ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A"))),
        )

        val executor = Executors.newSingleThreadExecutor()
        try {
            val future = executor.submit<ChannelReconcileResponse> {
                worker.reconcile(ChannelReconcileRequest())
            }
            assertTrue(enteredFeign.await(5, TimeUnit.SECONDS))

            // Second concurrent full reconcile must fail with 5043
            val conflict = assertThrows(BusinessException::class.java) {
                worker.reconcile(ChannelReconcileRequest())
            }
            assertEquals(BusinessException.CHANNEL_RECONCILE_IN_PROGRESS, conflict.code)

            // Scheduled reconcile skips quietly while busy
            assertNull(worker.scheduledReconcile())

            releaseFeign.countDown()
            val fullRes = future.get(5, TimeUnit.SECONDS)
            assertEquals(1, fullRes.recalculatedSkus)
        } finally {
            executor.shutdownNow()
        }

        // Scheduled reconcile runs after full lock is released
        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenReturn(
            ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A"))),
        )
        assertEquals(0, worker.scheduledReconcile()!!.dispatchedReports) // diff pruned since unchanged

        // Shop-scoped reconcile works and captures failure count if goods Feign throws
        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenThrow(RuntimeException("goods timeout"))
        val shopFailRes = worker.reconcile(ChannelReconcileRequest(shopCode = "shop-a", forceReport = true))
        assertEquals(listOf("SKU-1"), shopFailRes.failedSkus)
        assertEquals(
            1.0,
            meterRegistry.counter("waves_channel_recalc_total", "reason", "MANUAL_RECONCILE", "outcome", "failure").count(),
        )
    }

    @Test
    fun `two worker replicas sharing distributed lock execute scheduled reconcile once and allow manual reconcile during cooldown`() {
        val sharedLock = cc.miaooo.waves.common.lock.LocalDistributedLock(clock = clock)
        val localProps = ChannelInventoryProperties(
            debounceMs = 2000L,
            maxWaitMs = 10000L,
            workerBatchSize = 50,
            workerEnabled = true,
            zeroOnOffSale = false,
            reconcile = ChannelInventoryProperties.ReconcileProperties(
                enabled = true,
                intervalMs = 60_000L,
                lockTtlMs = 30_000L,
                lockMaxHoldMs = 120_000L,
                cadenceRatio = 0.8,
            ),
        )
        val scopeResolver = WarehouseScopeResolver()
        val centralService = CentralInventoryService(inventoryRepo, warehouseRepo, scopeResolver)
        val skuRuleService = ShopSkuInventoryRuleService(skuRuleRepo, shopRuleRepo)

        fun createWorker() = ChannelInventoryRecalcWorker(
            properties = localProps,
            queueRepository = queueRepo,
            inventoryRepository = inventoryRepo,
            warehouseRepository = warehouseRepo,
            shopInventoryRuleRepository = shopRuleRepo,
            shopSkuInventoryRuleRepository = skuRuleRepo,
            logicalInventoryRepository = logicalRepo,
            logicalInventoryFlowRepository = flowRepo,
            snapshotRepository = snapshotRepo,
            goodsFeignClient = goodsFeignClient,
            activeShopProvider = NoOpActiveShopProvider,
            warehouseScopeResolver = scopeResolver,
            centralInventoryService = centralService,
            shopSkuInventoryRuleService = skuRuleService,
            logicalInventoryAllocator = LogicalInventoryAllocator(),
            sellableQtyStrategy = DirectSkuSellableQtyStrategy(),
            eventPublisher = publisher,
            transactionTemplate = null,
            meterRegistry = meterRegistry,
            clock = clock,
            distributedLock = sharedLock,
        )

        val replica1 = createWorker()
        val replica2 = createWorker()

        val enteredFeign = CountDownLatch(1)
        val releaseFeign = CountDownLatch(1)
        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenAnswer {
            enteredFeign.countDown()
            releaseFeign.await(5, TimeUnit.SECONDS)
            ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A")))
        }

        val executor = Executors.newSingleThreadExecutor()
        try {
            val f1 = executor.submit<ChannelReconcileResponse?> { replica1.scheduledReconcile() }
            assertTrue(enteredFeign.await(5, TimeUnit.SECONDS))

            // While replica1 holds lock, replica2 scheduled reconcile skips and manual full reconcile throws 5043
            assertNull(replica2.scheduledReconcile())
            val conflict = assertThrows(BusinessException::class.java) {
                replica2.reconcile(ChannelReconcileRequest())
            }
            assertEquals(BusinessException.CHANNEL_RECONCILE_IN_PROGRESS, conflict.code)

            releaseFeign.countDown()
            assertEquals(1, f1.get(5, TimeUnit.SECONDS)!!.recalculatedSkus)
        } finally {
            executor.shutdownNow()
        }

        // During cadence cooldown, replica2 scheduled reconcile skips quietly
        assertNull(replica2.scheduledReconcile())

        // Manual full reconcile ignores cadence cooldown and succeeds immediately
        Mockito.`when`(goodsFeignClient.listGoodsBySkuCode("SKU-1")).thenReturn(
            ResponseDto.success(listOf(listing("SHOP-A", "PSKU-A"))),
        )
        assertEquals(1, replica2.reconcile(ChannelReconcileRequest()).recalculatedSkus)

        // After cooldown expires (48s), scheduled reconcile runs again
        clock.advanceSeconds(49)
        assertEquals(1, replica2.scheduledReconcile()!!.recalculatedSkus)
    }
}
