package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import cc.miaooo.waves.common.event.SellableInventoryReportRequestedPayload
import cc.miaooo.waves.ordersync.report.repository.InMemoryInventoryReportRecordRepository
import cc.miaooo.waves.ordersync.report.repository.InMemoryInventoryReportStateRepository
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
    private lateinit var properties: InventoryReportProperties
    private lateinit var mockReporter: MockInventoryReporter
    private lateinit var amazonReporter: AmazonInventoryReporter
    private lateinit var meterRegistry: SimpleMeterRegistry
    private lateinit var service: InventoryReportService

    @BeforeEach
    fun setUp() {
        stateRepo = InMemoryInventoryReportStateRepository()
        recordRepo = InMemoryInventoryReportRecordRepository()
        properties = InventoryReportProperties(
            mock = InventoryReportProperties.MockProperties(enabled = true, failPlatformSkus = emptyList()),
            amazon = InventoryReportProperties.AmazonProperties(enabled = false),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneId.of("UTC"))
        mockReporter = MockInventoryReporter(properties, fixedClock)
        amazonReporter = AmazonInventoryReporter(properties)
        meterRegistry = SimpleMeterRegistry()
        service = InventoryReportService(
            stateRepository = stateRepo,
            recordRepository = recordRepo,
            reporters = listOf(amazonReporter, mockReporter),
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
    fun `unsupported platform when all reporters disabled records SKIPPED_UNSUPPORTED without throwing`() {
        properties.mock.enabled = false
        properties.amazon.enabled = false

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
    fun `platform specific reporter takes precedence over mock and throws on failure for Kafka retry and DLT`() {
        // Fault-injected mock throws IllegalStateException
        properties.mock.failPlatformSkus = listOf("shop-a:PSKU-FAIL")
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
        properties.amazon.enabled = true
        val ex = assertThrows(UnsupportedOperationException::class.java) {
            service.handleReportRequest(event("req-amz", platform = SalesPlatform.AMAZON, version = 1L))
        }
        assertTrue(ex.message!!.contains("AmazonInventoryReporter"))
    }

    @Test
    fun `default autowired constructor resolves mock stocks via reporters list and MockInventoryReporter clear works`() {
        val secondaryReporter = MockInventoryReporter(properties)
        val autowiredService = InventoryReportService(
            stateRepository = stateRepo,
            recordRepository = recordRepo,
            reporters = listOf(secondaryReporter),
            mockInventoryReporter = null,
            meterRegistry = null,
        )
        assertEquals(InventoryReportStatus.SUCCESS, autowiredService.handleReportRequest(event("req-auto", version = 1L)))
        assertEquals(1, autowiredService.listMockPlatformStocks(null, null).size)
        secondaryReporter.clear()
        assertTrue(autowiredService.listMockPlatformStocks(null, null).isEmpty())
    }
}
