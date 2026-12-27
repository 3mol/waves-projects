package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
import cc.miaooo.waves.ordersync.report.InventoryReportCommand
import cc.miaooo.waves.ordersync.report.InventoryReportReceipt
import cc.miaooo.waves.ordersync.report.InventoryReporter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime

class SyncSpiContractTest {

    @Test
    fun `platform adapter port defaults match by platform and class simple name`() {
        val dummyPuller = object : PlatformProductPuller {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override val shopCode: String = "MEDUSA"
            override val adapterKey: String = "medusa:products:MEDUSA"
            override val mapperVersion: Int = 1

            override fun pullProducts(cursor: SyncCursor?, limit: Int): ProductPullBatch =
                ProductPullBatch(documents = emptyList(), nextCursor = cursor, hasMore = false)

            override fun mapDocument(shopCode: String, rawPayloadJson: String): List<ExternalProduct> =
                emptyList()
        }

        assertThat(dummyPuller.supports(SalesPlatform.INDEPENDENT, "MEDUSA")).isTrue()
        assertThat(dummyPuller.supports(SalesPlatform.AMAZON, "AMZ")).isFalse()
        assertThat(dummyPuller.pullProductsBySkus(setOf("SKU-1"))).isEmpty()
        assertThat(dummyPuller.adapterName).isNotNull()

        val capabilities = PlatformCapability.entries
        assertThat(capabilities).containsExactly(
            PlatformCapability.PULL_PRODUCTS,
            PlatformCapability.PULL_ORDERS,
            PlatformCapability.PUSH_TRACKING,
            PlatformCapability.PUSH_SELLABLE_STOCK,
            PlatformCapability.PUSH_ORDER_CANCEL,
        )
    }

    @Test
    fun `exception hierarchy preserves adapter metadata and cause`() {
        val root = IllegalStateException("timeout")
        val retryable = PlatformRetryableException("medusa", 429, "rate limited", root)
        val retryableDefault = PlatformRetryableException("medusa", message = "retry")
        val permanent = PlatformPermanentException("medusa", "SKU_NOT_FOUND", "missing sku", root)
        val permanentDefault = PlatformPermanentException("medusa", message = "bad")

        assertThat(retryable.adapterName).isEqualTo("medusa")
        assertThat(retryable.httpStatus).isEqualTo(429)
        assertThat(retryable.message).isEqualTo("rate limited")
        assertThat(retryable.cause).isSameAs(root)
        assertThat(retryableDefault.httpStatus).isNull()

        assertThat(permanent.adapterName).isEqualTo("medusa")
        assertThat(permanent.errorCode).isEqualTo("SKU_NOT_FOUND")
        assertThat(permanent.message).isEqualTo("missing sku")
        assertThat(permanent.cause).isSameAs(root)
        assertThat(permanentDefault.errorCode).isNull()
    }

    @Test
    fun `transitional interfaces and dto fields work as expected`() {
        val sync = object : OrderSynchronizer {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val intervalMs: Long = 1000L
            override fun pull(): List<PlatformOrder> = emptyList()
        }
        assertThat(sync.enabled).isTrue()
        assertThat(sync.initialDelayMs).isEqualTo(0L)
        sync.onBatchPublished(emptyList())

        val reporter = object : InventoryReporter {
            override val platform: SalesPlatform = SalesPlatform.SHOPIFY
            override val enabled: Boolean = false
            override fun report(command: InventoryReportCommand): InventoryReportReceipt =
                InventoryReportReceipt(adapterName, "ext-1", "ok")
        }
        val repCmd = InventoryReportCommand("r-1", "SHOP-1", "PSKU-1", "SKU-1", SalesPlatform.SHOPIFY, 9, 2L, true)
        val repReceipt = reporter.report(repCmd)
        assertThat(reporter.supports(SalesPlatform.SHOPIFY, "SHOP-1")).isTrue()
        assertThat(reporter.supports(SalesPlatform.AMAZON, "SHOP-1")).isFalse()
        assertThat(repCmd.forceReport).isTrue()
        assertThat(repReceipt.externalRequestId).isEqualTo("ext-1")

        val now = Instant.parse("2026-12-26T00:00:00Z")
        val localNow = LocalDateTime.of(2026, 12, 26, 10, 0)
        val cursor = SyncCursor(timestamp = now, lastId = "ord_1", opaqueToken = "tok_1")
        assertThat(SyncCursor().timestamp).isNull()
        assertThat(cursor.opaqueToken).isEqualTo("tok_1")

        val rawProduct = RawExternalProduct("prod_1", now, "{}", "published", listOf("SKU-1"))
        val productBatch = ProductPullBatch(listOf(rawProduct), cursor, true)
        val extProduct = ExternalProduct(
            shopCode = "MEDUSA",
            salesPlatform = SalesPlatform.INDEPENDENT,
            externalProductId = "prod_1",
            externalVariantId = "var_1",
            platformSku = "SKU-1",
            title = "Shirt",
            variantTitle = "Size S",
            status = "published",
            currencyCode = "USD",
            listPrice = BigDecimal("19.99"),
            attributes = mapOf("color" to "black"),
            externalInventoryMetaJson = """{"inventory_item_id":"iitem_1"}""",
            updatedAt = now,
        )
        assertThat(rawProduct.externalUpdatedAt).isEqualTo(now)
        assertThat(rawProduct.statusHint).isEqualTo("published")
        assertThat(rawProduct.skuHints).containsExactly("SKU-1")
        assertThat(productBatch.hasMore).isTrue()
        assertThat(productBatch.nextCursor).isEqualTo(cursor)
        assertThat(extProduct.variantTitle).isEqualTo("Size S")
        assertThat(extProduct.currencyCode).isEqualTo("USD")
        assertThat(extProduct.listPrice).isEqualTo(BigDecimal("19.99"))
        assertThat(extProduct.attributes).containsEntry("color", "black")
        assertThat(extProduct.externalInventoryMetaJson).contains("iitem_1")
        assertThat(extProduct.updatedAt).isEqualTo(now)

        val rawOrder = RawExternalOrder("ord_1", now, now, "{}", "pending", "captured")
        val extOrderItem = ExternalOrderItem("SKU-1", 2, BigDecimal.TEN, "line_1")
        val extOrder = ExternalOrder(
            salesOrderCode = "MEDUSA-ord_1",
            platformOrderNo = "ord_1",
            salesPlatform = SalesPlatform.INDEPENDENT,
            shopCode = "MEDUSA",
            currencyCode = "USD",
            items = listOf(extOrderItem),
            placedAt = localNow,
        )
        val mapped: OrderMapResult = OrderMapResult.Mapped(extOrder)
        val skipped: OrderMapResult = OrderMapResult.Skipped("canceled")
        val orderBatch = OrderPullBatch(listOf(rawOrder), cursor, true)
        assertThat(rawOrder.externalCreatedAt).isEqualTo(now)
        assertThat(rawOrder.externalUpdatedAt).isEqualTo(now)
        assertThat(rawOrder.paymentStatusHint).isEqualTo("captured")
        assertThat(extOrderItem.externalLineItemId).isEqualTo("line_1")
        assertThat(extOrder.currencyCode).isEqualTo("USD")
        assertThat(orderBatch.documents).hasSize(1)
        assertThat(orderBatch.nextCursor).isEqualTo(cursor)
        assertThat(orderBatch.hasMore).isTrue()
        assertThat(mapped).isInstanceOf(OrderMapResult.Mapped::class.java)
        assertThat(skipped).isInstanceOf(OrderMapResult.Skipped::class.java)

        val trackingCmd = PushTrackingCommand(
            salesOrderCode = "SO-1",
            platformOrderNo = "ord_1",
            shopCode = "MEDUSA",
            salesPlatform = SalesPlatform.INDEPENDENT,
            fulfillmentOrderCode = "FO-1",
            packageCode = "PKG-1",
            shipmentCode = "SHP-1",
            channelCode = "DHL",
            trackingNo = "TRK-1",
            trackingUrl = "https://track.example/TRK-1",
            existingExternalFulfillmentId = "ful_0",
            items = listOf(TrackedItem("SKU-1", 1)),
        )
        val trackingReceipt = TrackingPushReceipt("medusa", "ful_1", "shp_1", TrackingWriteStage.SHIPPED, "ok")
        assertThat(trackingCmd.trackingUrl).isNotNull()
        assertThat(trackingCmd.existingExternalFulfillmentId).isEqualTo("ful_0")
        assertThat(trackingReceipt.externalShipmentId).isEqualTo("shp_1")
        assertThat(TrackingWriteStage.entries).containsExactly(
            TrackingWriteStage.FULFILLMENT_CREATED,
            TrackingWriteStage.SHIPPED,
        )

        val invCmd = PushInventoryCommand("req-1", "MEDUSA", "PSKU-1", "SKU-1", SalesPlatform.INDEPENDENT, 5, 1L, false, "{}")
        val invReceipt = InventoryPushReceipt("medusa", "ext-1", "ok", """{"location_id":"sloc_1"}""")
        assertThat(invCmd.externalInventoryMetaJson).isEqualTo("{}")
        assertThat(invReceipt.refreshedInventoryMetaJson).contains("sloc_1")

        val cancelCmd = PushOrderCancelCommand("SO-1", "ord_1", "MEDUSA", SalesPlatform.INDEPENDENT, "buyer")
        val cancelReceipt = OrderCancelPushReceipt("medusa", "ord_1", alreadyCancelled = true, "ok")
        assertThat(cancelCmd.reason).isEqualTo("buyer")
        assertThat(cancelReceipt.alreadyCancelled).isTrue()

        val cursorRec = CursorRecord("k", SalesPlatform.INDEPENDENT, "MEDUSA", "2026-12-26T00:00:00Z", "ord_1")
        val listing = ListingEntry("PSKU-1", "WAVESSHOP", SalesPlatform.INDEPENDENT)
        val legacyOrder = PlatformOrder("SO-1", "ord_1", SalesPlatform.INDEPENDENT, "MEDUSA", listOf(PlatformOrderItem("PSKU-1", 1, BigDecimal.ONE)), localNow)
        assertThat(cursorRec.lastOrderId).isEqualTo("ord_1")
        assertThat(listing.platformSku).isEqualTo("PSKU-1")
        assertThat(legacyOrder.items).hasSize(1)
    }
}
