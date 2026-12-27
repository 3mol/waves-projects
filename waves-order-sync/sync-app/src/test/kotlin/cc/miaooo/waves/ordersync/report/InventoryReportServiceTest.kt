package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import cc.miaooo.waves.common.event.SellableInventoryReportRequestedPayload
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import cc.miaooo.waves.ordersync.document.repository.InMemoryExternalProductSkuIndexRepository
import cc.miaooo.waves.ordersync.report.repository.InMemoryInventoryReportRecordRepository
import cc.miaooo.waves.ordersync.report.repository.InMemoryInventoryReportStateRepository
import cc.miaooo.waves.ordersync.spi.InventoryPushReceipt
import cc.miaooo.waves.ordersync.spi.PlatformInventoryPusher
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformRetryableException
import cc.miaooo.waves.ordersync.spi.PushInventoryCommand
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class InventoryReportServiceTest {

    private lateinit var stateRepo: InMemoryInventoryReportStateRepository
    private lateinit var recordRepo: InMemoryInventoryReportRecordRepository
    private lateinit var skuIndexRepo: InMemoryExternalProductSkuIndexRepository
    private lateinit var mockProps: MockInventoryReportProperties
    private lateinit var amazonProps: AmazonInventoryReportProperties
    private lateinit var mockReporter: MockInventoryReporter
    private lateinit var amazonReporter: AmazonInventoryReporter
    private lateinit var meterRegistry: SimpleMeterRegistry
    private lateinit var fixedClock: Clock
    private lateinit var service: InventoryReportService

    @BeforeEach
    fun setUp() {
        stateRepo = InMemoryInventoryReportStateRepository()
        recordRepo = InMemoryInventoryReportRecordRepository()
        skuIndexRepo = InMemoryExternalProductSkuIndexRepository()
        mockProps = MockInventoryReportProperties(enabled = true, failPlatformSkus = emptyList())
        amazonProps = AmazonInventoryReportProperties(enabled = false)
        fixedClock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneId.of("UTC"))
        mockReporter = MockInventoryReporter(mockProps, fixedClock)
        amazonReporter = AmazonInventoryReporter(amazonProps)
        meterRegistry = SimpleMeterRegistry()
        service = InventoryReportService(
            stateRepository = stateRepo,
            recordRepository = recordRepo,
            pushers = listOf(amazonReporter, mockReporter),
            skuIndexRepository = skuIndexRepo,
            mockInventoryReporter = mockReporter,
            meterRegistry = meterRegistry,
            clock = fixedClock,
        )
    }

    private fun event(
        requestId: String,
        shopCode: String = "shop-a",
        platformSku: String = "PSKU-1",
        skuCode: String = "SKU-1",
        platform: SalesPlatform = SalesPlatform.AMAZON,
        qty: Int = 50,
        version: Long = 1L,
        forceReport: Boolean = false,
    ) = SellableInventoryReportRequested(
        aggregateId = "${shopCode.trim().uppercase()}:$platformSku",
        payload = SellableInventoryReportRequestedPayload(
            reportRequestId = requestId,
            shopCode = shopCode,
            platformSku = platformSku,
            skuCode = skuCode,
            salesPlatform = platform,
            sellableQty = qty,
            reportVersion = version,
            forceReport = forceReport,
            sellableSource = SellableStockSource.LOGICAL,
            baseQty = qty,
            safetyStock = 0,
            triggerReason = ChannelRecalcTriggerReason.INVENTORY_CHANGED,
        ),
    )

    @Test
    fun `happy path applies report, deduplicates identical requestId, and enforces monotonic reportVersion unless forceReport`() {
        // 1. Initial v2 report succeeds via MockInventoryReporter fallback
        assertEquals(InventoryReportStatus.SUCCESS, service.handleReportRequest(event("req-1", qty = 55, version = 2L)))

        val state = stateRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")!!
        assertEquals(2L, state.lastAppliedVersion)
        assertEquals(55, state.lastReportedQty)
        assertEquals(InventoryReportStatus.SUCCESS, state.lastStatus)
        assertEquals("MOCK-REP-req-1", state.lastExternalRequestId)

        val mockStocks = service.listMockPlatformStocks("shop-a", "PSKU-1")
        assertEquals(1, mockStocks.size)
        assertEquals(55, mockStocks.single().sellableQty)
        assertEquals(2L, mockStocks.single().reportVersion)

        // 2. Duplicate reportRequestId -> idempotent return without duplicating records or updating qty
        assertEquals(InventoryReportStatus.SUCCESS, service.handleReportRequest(event("req-1", qty = 1, version = 99L)))
        assertEquals(1, recordRepo.findAll().size)
        assertEquals(55, stateRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")!!.lastReportedQty)

        // 3. Stale version (v1 <= applied v2) with forceReport=false -> SKIPPED_STALE, mock stock preserved at 55!
        assertEquals(InventoryReportStatus.SKIPPED_STALE, service.handleReportRequest(event("req-2", qty = 10, version = 1L)))
        assertEquals(55, service.listMockPlatformStocks("SHOP-A", "PSKU-1").single().sellableQty)
        assertEquals(1.0, meterRegistry.counter("waves_inventory_report_stale_skipped_total").count())

        // 4. Re-push with forceReport=true even at version=2 -> bypasses stale check and updates qty cleanly
        assertEquals(
            InventoryReportStatus.SUCCESS,
            service.handleReportRequest(event("req-3", qty = 42, version = 2L, forceReport = true)),
        )
        assertEquals(42, service.listMockPlatformStocks("SHOP-A", "PSKU-1").single().sellableQty)
        assertEquals(2L, stateRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")!!.lastAppliedVersion)

        // Metrics verified
        assertEquals(
            2.0,
            meterRegistry.counter("waves_inventory_report_total", "platform", "AMAZON", "status", "SUCCESS").count(),
        )
        assertEquals(2L, meterRegistry.timer("waves_inventory_report_duration", "platform", "AMAZON").count())

        // Query methods verified
        assertEquals(1L, service.listStates("SHOP-A", null, SalesPlatform.AMAZON, PageRequest.of(0, 10)).total)
        assertEquals(3L, service.listRecords("SHOP-A", "PSKU-1", null, PageRequest.of(0, 10)).total)
        assertEquals(1L, service.listRecords(null, null, InventoryReportStatus.SKIPPED_STALE, PageRequest.of(0, 10)).total)
    }

    @Test
    fun `unsupported platform when all pushers disabled records SKIPPED_UNSUPPORTED without throwing`() {
        mockProps.enabled = false
        amazonProps.enabled = false

        val status = service.handleReportRequest(event("req-unsup", platform = SalesPlatform.SHOPIFY, version = 1L))
        assertEquals(InventoryReportStatus.SKIPPED_UNSUPPORTED, status)

        val state = stateRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")!!
        assertEquals(0L, state.lastAppliedVersion)
        assertEquals(InventoryReportStatus.SKIPPED_UNSUPPORTED, state.lastStatus)
        assertNotNull(state.lastError)

        val rec = recordRepo.findByReportRequestId("req-unsup")!!
        assertEquals("NONE", rec.adapterName)
        assertNull(rec.externalRequestId)
    }

    @Test
    fun `platform specific pusher takes precedence over mock and throws on retryable failure`() {
        // Fault-injected mock throws IllegalStateException
        mockProps.failPlatformSkus = listOf("shop-a:PSKU-FAIL")
        assertThrows(IllegalStateException::class.java) {
            service.handleReportRequest(event("req-fail-mock", platformSku = "PSKU-FAIL", version = 1L))
        }
        assertEquals(
            1.0,
            meterRegistry.counter("waves_inventory_report_total", "platform", "AMAZON", "status", "FAILED").count(),
        )
        // Version state was NOT advanced on failure
        assertEquals(0L, stateRepo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-FAIL")?.lastAppliedVersion ?: 0L)

        // Enabling placeholder AmazonInventoryReporter selects it ahead of Mock and throws UnsupportedOperationException
        amazonProps.enabled = true
        val ex = assertThrows(UnsupportedOperationException::class.java) {
            service.handleReportRequest(event("req-amz", platform = SalesPlatform.AMAZON, version = 1L))
        }
        assertTrue(ex.message!!.contains("AmazonInventoryReporter"))
    }

    @Test
    fun `isolates MEDUSA vs WAVESSHOP under INDEPENDENT and passes and writes back inventorySyncMeta`() {
        val capturedCommands = mutableListOf<PushInventoryCommand>()
        val medusaPusher = object : PlatformInventoryPusher {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override val adapterName: String = "StubMedusaPusher"
            override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
                platform == SalesPlatform.INDEPENDENT && shopCode.equals("MEDUSA", ignoreCase = true)

            override fun pushInventory(command: PushInventoryCommand): InventoryPushReceipt {
                capturedCommands.add(command)
                val refreshed = if (command.platformSku == "PSKU-HEAL") {
                    """{"inventory_item_id":"iitem_healed","location_id":"sloc_healed","has_location_level":true}"""
                } else {
                    null
                }
                return InventoryPushReceipt(adapterName, "MED-1", "ok", refreshed)
            }
        }

        skuIndexRepo.save(
            ExternalProductSkuIndex().apply {
                shopCode = "MEDUSA"
                platformSku = "PSKU-HOT"
                salesPlatform = SalesPlatform.INDEPENDENT
                externalProductId = "prod_1"
                externalVariantId = "var_1"
                inventorySyncMeta = """{"inventory_item_id":"iitem_hot","location_id":"sloc_hot","has_location_level":true}"""
            },
        )

        val svc = InventoryReportService(
            stateRepository = stateRepo,
            recordRepository = recordRepo,
            pushers = listOf(medusaPusher, mockReporter),
            skuIndexRepository = skuIndexRepo,
            mockInventoryReporter = mockReporter,
            meterRegistry = meterRegistry,
            clock = fixedClock,
        )

        // 1. WAVESSHOP (also INDEPENDENT) must NOT route to MEDUSA pusher; falls back to Mock
        val wsStatus = svc.handleReportRequest(
            event("req-ws", shopCode = "WAVESSHOP", platformSku = "PSKU-WS", platform = SalesPlatform.INDEPENDENT, qty = 10, version = 1L),
        )
        assertEquals(InventoryReportStatus.SUCCESS, wsStatus)
        assertEquals("MockInventoryReporter", recordRepo.findByReportRequestId("req-ws")!!.adapterName)
        assertTrue(capturedCommands.isEmpty())

        // 2. MEDUSA hot-path receives local inventorySyncMeta
        val hotStatus = svc.handleReportRequest(
            event("req-med-hot", shopCode = "MEDUSA", platformSku = "PSKU-HOT", platform = SalesPlatform.INDEPENDENT, qty = 15, version = 1L),
        )
        assertEquals(InventoryReportStatus.SUCCESS, hotStatus)
        assertEquals("StubMedusaPusher", recordRepo.findByReportRequestId("req-med-hot")!!.adapterName)
        assertTrue(capturedCommands.last().externalInventoryMetaJson!!.contains("iitem_hot"))

        // 3. MEDUSA cold-path self-heal inserts refreshed meta into skuIndexRepo
        val healStatus = svc.handleReportRequest(
            event("req-med-heal", shopCode = "MEDUSA", platformSku = "PSKU-HEAL", platform = SalesPlatform.INDEPENDENT, qty = 8, version = 1L),
        )
        assertEquals(InventoryReportStatus.SUCCESS, healStatus)
        val healedIdx = skuIndexRepo.findByShopCodeAndPlatformSku("MEDUSA", "PSKU-HEAL")
        assertNotNull(healedIdx)
        assertTrue(healedIdx!!.inventorySyncMeta.contains("iitem_healed"))
    }

    @Test
    fun `persists FAILED for PlatformPermanentException without throwing and rethrows PlatformRetryableException`() {
        val failingPusher = object : PlatformInventoryPusher {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override val adapterName: String = "FailingMedusaPusher"
            override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
                platform == SalesPlatform.INDEPENDENT && shopCode == "MEDUSA"

            override fun pushInventory(command: PushInventoryCommand): InventoryPushReceipt {
                if (command.platformSku == "PSKU-PERM") {
                    throw PlatformPermanentException(adapterName, "MEDUSA_SKU_NOT_FOUND", "SKU missing")
                }
                throw PlatformRetryableException(adapterName, 503, "service unavailable")
            }
        }
        val svc = InventoryReportService(
            stateRepository = stateRepo,
            recordRepository = recordRepo,
            pushers = listOf(failingPusher),
            skuIndexRepository = skuIndexRepo,
            mockInventoryReporter = null,
            meterRegistry = meterRegistry,
            clock = fixedClock,
        )

        val permStatus = svc.handleReportRequest(
            event("req-perm", shopCode = "MEDUSA", platformSku = "PSKU-PERM", platform = SalesPlatform.INDEPENDENT, version = 3L),
        )
        assertEquals(InventoryReportStatus.FAILED, permStatus)
        val permState = stateRepo.findByShopCodeAndPlatformSku("MEDUSA", "PSKU-PERM")!!
        assertEquals(InventoryReportStatus.FAILED, permState.lastStatus)
        assertEquals(0L, permState.lastAppliedVersion)
        assertEquals("SKU missing", permState.lastError)
        assertEquals(InventoryReportStatus.FAILED, recordRepo.findByReportRequestId("req-perm")!!.status)

        assertThrows(PlatformRetryableException::class.java) {
            svc.handleReportRequest(
                event("req-retry", shopCode = "MEDUSA", platformSku = "PSKU-RETRY", platform = SalesPlatform.INDEPENDENT, version = 1L),
            )
        }
    }

    @Test
    fun `default autowired constructor resolves mock stocks via pushers list and MockInventoryReporter clear works`() {
        val secondaryReporter = MockInventoryReporter(mockProps)
        val autowiredService = InventoryReportService(
            stateRepository = stateRepo,
            recordRepository = recordRepo,
            pushers = listOf(secondaryReporter),
            skuIndexRepository = null,
            mockInventoryReporter = null,
            meterRegistry = null,
        )
        assertEquals(InventoryReportStatus.SUCCESS, autowiredService.handleReportRequest(event("req-auto", version = 1L)))
        assertEquals(1, autowiredService.listMockPlatformStocks(null, null).size)
        secondaryReporter.clear()
        assertTrue(autowiredService.listMockPlatformStocks(null, null).isEmpty())
    }
}
