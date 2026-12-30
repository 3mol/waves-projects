package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.PublishChannelConfigPayload
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishPricePayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantPayload
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.common.secret.ShopSecretConfig
import cc.miaooo.waves.common.secret.ShopSecretSnapshot
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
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
            PlatformCapability.PUSH_PRODUCTS,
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

        val sc = ChannelSalesChannelOption("sc_1", "Default", disabled = false)
        val sp = ChannelShippingProfileOption("sp_1", "Default Profile", "default")
        val rg = ChannelRegionOption("reg_1", "EU", "eur", listOf("DE", "FR"))
        val sl = ChannelStockLocationOption("sloc_1", "Main")
        val cat = ChannelCategoryOption("pcat_1", "Tees", "tees", active = true, parentCategoryId = null)
        val meta = ChannelPublishMetadata(
            shopCode = "MEDUSA",
            salesPlatform = SalesPlatform.INDEPENDENT,
            adapterName = "dummy-pusher",
            reachable = true,
            errorMessage = null,
            salesChannels = listOf(sc),
            shippingProfiles = listOf(sp),
            regions = listOf(rg),
            supportedCurrencies = listOf("eur", "usd"),
            stockLocations = listOf(sl),
            categories = listOf(cat),
            fetchedAt = now,
        )
        val pushCmd = PushProductCommand(
            publishRequestId = "PUB-1",
            listingId = 10L,
            spuCode = "SPU-1",
            shopCode = "MEDUSA",
            salesPlatform = SalesPlatform.INDEPENDENT,
            targetStatus = "published",
            existingExternalProductId = "prod_1",
            title = "Tee",
            subtitle = "Cotton",
            handle = "waves-medusa-spu-1",
            description = "Nice tee",
            thumbnailUrl = "https://img.example/1.png",
            imageUrls = listOf("https://img.example/1.png"),
            options = listOf(PublishOptionPayload("Size", listOf("S"))),
            channelConfig = PublishChannelConfigPayload(salesChannelIds = listOf("sc_1"), shippingProfileId = "sp_1"),
            variants = listOf(
                PublishVariantPayload(
                    skuCode = "SKU-1",
                    platformSku = "SKU-1",
                    variantTitle = "S",
                    options = mapOf("Size" to "S"),
                    prices = listOf(PublishPricePayload("usd", BigDecimal("19.99"))),
                ),
            ),
        )
        val unpubCmd = UnpublishProductCommand("UNPUB-1", 10L, "SPU-1", "MEDUSA", SalesPlatform.INDEPENDENT, "prod_1", "waves-medusa-spu-1")
        val mapping = PublishedVariantMapping("SKU-1", "SKU-1", "var_1", "S", """{"inventory_item_id":"iitem_1"}""")
        val receipt = ProductPushReceipt(
            adapterName = "dummy-pusher",
            externalProductId = "prod_1",
            externalStatus = "published",
            externalUpdatedAt = now,
            variantMappings = listOf(mapping),
            rawProductJson = "{}",
            stepLogs = listOf(PublishStepLog("create", "创建", "SUCCESS", 12L)),
        )
        val pusher = object : PlatformProductPusher {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override fun fetchPublishMetadata(shopCode: String, forceRefresh: Boolean): ChannelPublishMetadata = meta
            override fun pushProduct(command: PushProductCommand): ProductPushReceipt = receipt
            override fun unpublishProduct(command: UnpublishProductCommand): ProductPushReceipt = receipt
        }
        val root = IllegalStateException("sku conflict")
        val pushEx = PlatformProductPushException("dummy-pusher", "SKU_CONFLICT", "SKU 已存在", false, receipt.stepLogs, root)
        assertThat(pusher.fetchPublishMetadata("MEDUSA").reachable).isTrue()
        assertThat(pusher.pushProduct(pushCmd).externalProductId).isEqualTo("prod_1")
        assertThat(pusher.unpublishProduct(unpubCmd).externalStatus).isEqualTo("published")
        assertThat(meta.salesChannels).containsExactly(sc)
        assertThat(meta.shippingProfiles).containsExactly(sp)
        assertThat(meta.regions).containsExactly(rg)
        assertThat(meta.supportedCurrencies).containsExactly("eur", "usd")
        assertThat(meta.stockLocations).containsExactly(sl)
        assertThat(meta.categories).containsExactly(cat)
        assertThat(meta.fetchedAt).isEqualTo(now)
        assertThat(meta.errorMessage).isNull()
        assertThat(mapping.skuCode).isEqualTo("SKU-1")
        assertThat(mapping.platformSku).isEqualTo("SKU-1")
        assertThat(mapping.externalVariantId).isEqualTo("var_1")
        assertThat(mapping.variantTitle).isEqualTo("S")
        assertThat(mapping.inventoryMetaJson).contains("iitem_1")
        assertThat(pushEx.errorCode).isEqualTo("SKU_CONFLICT")
        assertThat(pushEx.errorSummary).isEqualTo("SKU 已存在")
        assertThat(pushEx.retryable).isFalse()
        assertThat(pushEx.stepLogs).hasSize(1)
        assertThat(pushEx.cause).isSameAs(root)
    }

    @Test
    fun `shop secret config provider and multi shop adapter helpers work`() {
        assertThat(EmptyShopSecretConfigProvider.listAll()).isEmpty()
        assertThat(EmptyShopSecretConfigProvider.findByShopCode("MEDUSA")).isNull()
        EmptyShopSecretConfigProvider.refreshNow()

        val authorizedMedusa = ShopSecretSnapshot(
            shopCode = "MEDUSA-1",
            shopName = "Medusa 1",
            salesPlatform = SalesPlatform.INDEPENDENT,
            status = 1,
            secretConfig = ShopSecretConfig(true, MedusaPlatformSecret("sk_123456")),
        )
        val disabledMedusa = ShopSecretSnapshot(
            shopCode = "MEDUSA-2",
            shopName = "Medusa 2",
            salesPlatform = SalesPlatform.INDEPENDENT,
            status = 0,
            secretConfig = ShopSecretConfig(true, MedusaPlatformSecret("sk_999999")),
        )
        val unauthorizedMedusa = ShopSecretSnapshot(
            shopCode = "MEDUSA-3",
            shopName = "Medusa 3",
            salesPlatform = SalesPlatform.INDEPENDENT,
            status = 1,
            secretConfig = ShopSecretConfig(false, MedusaPlatformSecret("sk_888888")),
        )
        val provider = object : ShopSecretConfigProvider {
            override fun listAll(): List<ShopSecretSnapshot> = listOf(authorizedMedusa, disabledMedusa, unauthorizedMedusa)
        }
        assertThat(provider.findByShopCode("medusa-1")).isEqualTo(authorizedMedusa)
        assertThat(provider.findByShopCode("   ")).isNull()
        assertThat(provider.listAuthorized(SalesPlatform.INDEPENDENT)).containsExactly(authorizedMedusa)
        assertThat(provider.listAuthorized(SalesPlatform.AMAZON)).isEmpty()

        val singleAdapter = object : PlatformAdapterPort {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override val shopCode: String = "SINGLE"
            override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
                this.platform == platform && shopCode == "SINGLE"
        }
        assertThat(singleAdapter.isEnabledForShop(SalesPlatform.INDEPENDENT, "SINGLE")).isTrue()
        assertThat(singleAdapter.isEnabledForShop(SalesPlatform.INDEPENDENT, "OTHER")).isFalse()
        assertThat(singleAdapter.resolveActiveShopCodes()).containsExactly("SINGLE")

        val multiAdapter = object : MultiShopAdapterPort {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override fun activeShopCodes(): List<String> = listOf("SHOP-A", "SHOP-B")
            override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean =
                platform == SalesPlatform.INDEPENDENT && shopCode in activeShopCodes()
        }
        assertThat(multiAdapter.isEnabledForShop(SalesPlatform.INDEPENDENT, "SHOP-B")).isTrue()
        assertThat(multiAdapter.isEnabledForShop(SalesPlatform.INDEPENDENT, "SHOP-C")).isFalse()
        assertThat(multiAdapter.resolveActiveShopCodes()).containsExactly("SHOP-A", "SHOP-B")
    }
}
