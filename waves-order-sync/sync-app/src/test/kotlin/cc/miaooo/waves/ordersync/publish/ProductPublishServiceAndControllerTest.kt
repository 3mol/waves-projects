package cc.miaooo.waves.ordersync.publish

import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsPublishCompleted
import cc.miaooo.waves.common.event.GoodsPublishRequested
import cc.miaooo.waves.common.event.GoodsPublishRequestedPayload
import cc.miaooo.waves.common.event.PublishChannelConfigPayload
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishPricePayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import cc.miaooo.waves.ordersync.document.PayloadHashUtils
import cc.miaooo.waves.ordersync.document.repository.InMemoryExternalProductDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.InMemoryExternalProductSkuIndexRepository
import cc.miaooo.waves.ordersync.publish.entity.ProductPublishRecord
import cc.miaooo.waves.ordersync.publish.repository.InMemoryProductPublishRecordRepository
import cc.miaooo.waves.ordersync.publish.repository.jpa.JpaProductPublishRecordInner
import cc.miaooo.waves.ordersync.publish.repository.jpa.JpaProductPublishRecordRepositoryAdapter
import cc.miaooo.waves.ordersync.spi.ChannelPublishMetadata
import cc.miaooo.waves.ordersync.spi.ChannelSalesChannelOption
import cc.miaooo.waves.ordersync.spi.PlatformProductPushException
import cc.miaooo.waves.ordersync.spi.PlatformProductPusher
import cc.miaooo.waves.ordersync.spi.ProductPushReceipt
import cc.miaooo.waves.ordersync.spi.PublishedVariantMapping
import cc.miaooo.waves.ordersync.spi.PushProductCommand
import cc.miaooo.waves.ordersync.spi.UnpublishProductCommand
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.time.Instant
import java.util.Optional

@Tag("order-sync")
class ProductPublishServiceAndControllerTest {

    private fun anyPushCmd(): PushProductCommand {
        ArgumentMatchers.any(PushProductCommand::class.java)
        return PushProductCommand("x", 0L, "x", "x", SalesPlatform.INDEPENDENT, "published", title = "x", handle = "x")
    }

    private fun anyUnpubCmd(): UnpublishProductCommand {
        ArgumentMatchers.any(UnpublishProductCommand::class.java)
        return UnpublishProductCommand("x", 0L, "x", "x", SalesPlatform.INDEPENDENT, null, "x")
    }

    private fun captureEvent(captor: ArgumentCaptor<GoodsPublishCompleted>): GoodsPublishCompleted {
        captor.capture()
        return GoodsPublishCompleted(
            aggregateId = "x",
            payload = cc.miaooo.waves.common.event.GoodsPublishCompletedPayload(
                publishRequestId = "x",
                listingId = 0L,
                spuCode = "x",
                shopCode = "x",
                action = PublishAction.CREATE_OR_UPDATE,
                success = false,
            ),
        )
    }

    private fun sampleEvent(
        requestId: String = "PUB-MEDUSA-SPU1-1",
        action: PublishAction = PublishAction.CREATE_OR_UPDATE,
        shopCode: String = "MEDUSA",
        existingExternalProductId: String? = null,
    ) = GoodsPublishRequested(
        aggregateId = "$shopCode:SPU-1",
        payload = GoodsPublishRequestedPayload(
            publishRequestId = requestId,
            listingId = 10L,
            spuCode = "SPU-1",
            shopCode = shopCode,
            salesPlatform = SalesPlatform.INDEPENDENT,
            action = action,
            targetStatus = if (action == PublishAction.UNPUBLISH) "draft" else "published",
            existingExternalProductId = existingExternalProductId,
            title = "Classic Tee",
            subtitle = "Cotton",
            handle = "waves-medusa-spu-1",
            description = "Nice tee",
            thumbnailUrl = "https://img.example/1.png",
            imageUrls = listOf("https://img.example/1.png"),
            options = listOf(PublishOptionPayload("Size", listOf("M"))),
            channelConfig = PublishChannelConfigPayload(
                salesChannelIds = listOf("sc_1"),
                shippingProfileId = "sp_1",
            ),
            variants = listOf(
                PublishVariantPayload(
                    skuCode = "SKU-1",
                    platformSku = "SKU-1",
                    variantTitle = "M",
                    options = mapOf("Size" to "M"),
                    prices = listOf(PublishPricePayload("usd", BigDecimal("29.50"))),
                ),
            ),
        ),
    )

    private fun enabledPusher(shop: String = "MEDUSA"): PlatformProductPusher {
        val pusher = Mockito.mock(PlatformProductPusher::class.java)
        Mockito.`when`(pusher.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(pusher.enabled).thenReturn(true)
        Mockito.`when`(pusher.adapterName).thenReturn("MedusaProductPusher")
        Mockito.`when`(pusher.shopCode).thenReturn(shop)
        Mockito.`when`(pusher.supports(SalesPlatform.INDEPENDENT, shop)).thenReturn(true)
        return pusher
    }

    @Test
    fun `fetchPublishMetadata handles matched disabled and missing adapters`() {
        val recordRepo = InMemoryProductPublishRecordRepository()
        val docRepo = InMemoryExternalProductDocumentRepository()
        val idxRepo = InMemoryExternalProductSkuIndexRepository()
        val publisher = Mockito.mock(EventPublisher::class.java)
        val pusher = enabledPusher()
        Mockito.`when`(pusher.fetchPublishMetadata("MEDUSA", false)).thenReturn(
            ChannelPublishMetadata(
                shopCode = "MEDUSA",
                salesPlatform = SalesPlatform.INDEPENDENT,
                adapterName = "MedusaProductPusher",
                reachable = true,
                salesChannels = listOf(ChannelSalesChannelOption("sc_1", "Default")),
                supportedCurrencies = listOf("eur", "usd"),
            ),
        )
        val service = ProductPublishService(recordRepo, docRepo, idxRepo, publisher, listOf(pusher), SimpleMeterRegistry())
        val controller = ProductPublishController(service)

        val ok = controller.fetchPublishMetadata("medusa", SalesPlatform.INDEPENDENT, false).data!!
        assertThat(ok.adapterEnabled).isTrue()
        assertThat(ok.reachable).isTrue()
        assertThat(ok.supportedCurrencies).containsExactly("eur", "usd")

        val missing = controller.fetchPublishMetadata("UNKNOWN").data!!
        assertThat(missing.adapterEnabled).isFalse()
        assertThat(missing.reachable).isFalse()
        assertThat(missing.adapterName).isEqualTo("NONE")

        Mockito.`when`(pusher.enabled).thenReturn(false)
        val disabled = controller.fetchPublishMetadata("MEDUSA").data!!
        assertThat(disabled.adapterEnabled).isFalse()
        assertThat(disabled.reachable).isFalse()
        assertThat(disabled.adapterName).isEqualTo("MedusaProductPusher")
    }

    @Test
    fun `handlePublishRequested persists record document sku index and publishes completed event`() {
        val recordRepo = InMemoryProductPublishRecordRepository()
        val docRepo = InMemoryExternalProductDocumentRepository()
        val idxRepo = InMemoryExternalProductSkuIndexRepository()
        val publisher = Mockito.mock(EventPublisher::class.java)
        val pusher = enabledPusher()
        val rawJson = """{"id":"prod_1","status":"published","variants":[{"id":"var_1","sku":"SKU-1"}]}"""
        val invMeta = """{"inventory_item_id":"ii_1","location_id":"sloc_1","has_location_level":true}"""
        val now = Instant.parse("2026-12-26T10:00:00Z")
        Mockito.`when`(pusher.pushProduct(anyPushCmd())).thenReturn(
            ProductPushReceipt(
                adapterName = "MedusaProductPusher",
                externalProductId = "prod_1",
                externalStatus = "published",
                externalUpdatedAt = now,
                variantMappings = listOf(PublishedVariantMapping("SKU-1", "SKU-1", "var_1", "M", invMeta)),
                rawProductJson = rawJson,
                stepLogs = listOf(PublishStepLog("create_product", "创建商品", "SUCCESS", 18L)),
            ),
        )
        val registry = SimpleMeterRegistry()
        val service = ProductPublishService(recordRepo, docRepo, idxRepo, publisher, listOf(pusher), registry)
        val consumer = GoodsPublishRequestedConsumer(service)

        val event = sampleEvent()
        consumer.onPublishRequested(event)

        val rec = recordRepo.findByPublishRequestId("PUB-MEDUSA-SPU1-1")!!
        assertThat(rec.status).isEqualTo(ProductPublishRecordStatus.SUCCESS)
        assertThat(rec.externalProductId).isEqualTo("prod_1")
        assertThat(rec.errorCode).isNull()

        val doc = docRepo.findByShopCodeAndExternalProductId("MEDUSA", "prod_1")!!
        assertThat(doc.projectionStatus).isEqualTo(DocumentProjectionStatus.PUBLISHED)
        assertThat(doc.payloadHash).isEqualTo(PayloadHashUtils.sha256Hex(rawJson))
        assertThat(doc.mappedSkuCount).isEqualTo(1)

        val idx = idxRepo.findByShopCodeAndPlatformSku("MEDUSA", "SKU-1")!!
        assertThat(idx.externalProductId).isEqualTo("prod_1")
        assertThat(idx.externalVariantId).isEqualTo("var_1")
        assertThat(idx.inventorySyncMeta).isEqualTo(invMeta)
        assertThat(idx.sourceDocumentId).isEqualTo(doc.id)

        val eventCaptor = ArgumentCaptor.forClass(GoodsPublishCompleted::class.java)
        Mockito.verify(publisher).publish(captureEvent(eventCaptor))
        val completed = eventCaptor.value.payload
        assertThat(completed.success).isTrue()
        assertThat(completed.externalProductId).isEqualTo("prod_1")
        assertThat(completed.variantResults).hasSize(1)
        assertThat(completed.variantResults.single().externalVariantId).isEqualTo("var_1")

        // 幂等重复消费直接跳过
        assertThat(service.handlePublishRequested(event)).isEqualTo(ProductPublishRecordStatus.SUCCESS)
        Mockito.verify(pusher, Mockito.times(1)).pushProduct(anyPushCmd())

        // 已成功记录调用重试幂等返回
        val controller = ProductPublishController(service)
        assertThat(controller.retryProductPublish("PUB-MEDUSA-SPU1-1").data!!.status)
            .isEqualTo(ProductPublishRecordStatus.SUCCESS)
        Mockito.verify(pusher, Mockito.times(1)).pushProduct(anyPushCmd())

        assertThat(registry.counter(
            "waves_channel_product_publish_total",
            "platform", "INDEPENDENT", "action", "CREATE_OR_UPDATE", "status", "SUCCESS",
        ).count()).isEqualTo(1.0)
    }

    @Test
    fun `handlePublishRequested handles unpublish permanent failure retryable failure unexpected error and unsupported`() {
        val recordRepo = InMemoryProductPublishRecordRepository()
        val docRepo = InMemoryExternalProductDocumentRepository()
        val idxRepo = InMemoryExternalProductSkuIndexRepository()
        val publisher = Mockito.mock(EventPublisher::class.java)
        val pusher = enabledPusher()
        val service = ProductPublishService(recordRepo, docRepo, idxRepo, publisher, listOf(pusher), null)
        val controller = ProductPublishController(service)

        // 1. Unpublish success
        Mockito.`when`(pusher.unpublishProduct(anyUnpubCmd())).thenReturn(
            ProductPushReceipt("MedusaProductPusher", "prod_1", "draft", rawProductJson = null),
        )
        assertThat(service.handlePublishRequested(sampleEvent("UNPUB-1", PublishAction.UNPUBLISH, existingExternalProductId = "prod_1")))
            .isEqualTo(ProductPublishRecordStatus.SUCCESS)

        // 2. Permanent failure (4xx): does not rethrow, publishes failure callback
        val permEx = PlatformProductPushException(
            adapterName = "MedusaProductPusher",
            errorCode = "SKU_CONFLICT",
            errorSummary = "SKU 已存在",
            retryable = false,
            stepLogs = listOf(PublishStepLog("create_product", "创建商品", "FAILED", 20L, 400, "SKU 冲突")),
        )
        Mockito.doThrow(permEx).`when`(pusher).pushProduct(anyPushCmd())
        assertThat(service.handlePublishRequested(sampleEvent("PUB-PERM")))
            .isEqualTo(ProductPublishRecordStatus.FAILED)
        assertThat(recordRepo.findByPublishRequestId("PUB-PERM")!!.errorCode).isEqualTo("SKU_CONFLICT")

        // 3. Retryable failure (5xx): persists FAILED and rethrows for Kafka retry
        val retryEx = PlatformProductPushException(
            adapterName = "MedusaProductPusher",
            errorCode = "UPSTREAM_UNAVAILABLE",
            errorSummary = "Medusa 服务暂时不可用",
            retryable = true,
            stepLogs = listOf(PublishStepLog("create_product", "创建商品", "FAILED", 30L, 502, "502")),
        )
        Mockito.doThrow(retryEx).`when`(pusher).pushProduct(anyPushCmd())
        assertThatThrownBy { service.handlePublishRequested(sampleEvent("PUB-RETRY")) }
            .isSameAs(retryEx)
        assertThat(recordRepo.findByPublishRequestId("PUB-RETRY")!!.status)
            .isEqualTo(ProductPublishRecordStatus.FAILED)

        // 4. Unexpected exception: wrapped into retryable PlatformProductPushException
        Mockito.doThrow(IllegalStateException("boom")).`when`(pusher).pushProduct(anyPushCmd())
        assertThatThrownBy { service.handlePublishRequested(sampleEvent("PUB-BOOM")) }
            .isInstanceOf(PlatformProductPushException::class.java)
        assertThat(recordRepo.findByPublishRequestId("PUB-BOOM")!!.errorCode).isEqualTo("UNEXPECTED_ERROR")

        // 5. Manual retry succeeds
        Mockito.doReturn(
            ProductPushReceipt("MedusaProductPusher", "prod_ok", "published", rawProductJson = """{"id":"prod_ok"}"""),
        ).`when`(pusher).pushProduct(anyPushCmd())
        val retried = controller.retryProductPublish("PUB-RETRY").data!!
        assertThat(retried.status).isEqualTo(ProductPublishRecordStatus.SUCCESS)
        assertThat(retried.retryCount).isEqualTo(1)

        // 6. Retry missing -> 404 BusinessException
        assertThatThrownBy { controller.retryProductPublish("NO-SUCH") }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SYNC_WRITEBACK_NOT_FOUND)

        // 7. Corrupted snapshot -> status invalid
        recordRepo.save(ProductPublishRecord().apply {
            publishRequestId = "BAD-JSON"
            status = ProductPublishRecordStatus.FAILED
            requestSnapshotJson = ""
        })
        assertThatThrownBy { controller.retryProductPublish("BAD-JSON") }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SYNC_WRITEBACK_STATUS_INVALID)

        // 8. Unsupported shop -> SKIPPED_UNSUPPORTED
        assertThat(service.handlePublishRequested(sampleEvent("PUB-UNSUP", shopCode = "OTHER_SHOP")))
            .isEqualTo(ProductPublishRecordStatus.SKIPPED_UNSUPPORTED)

        // 9. List filters
        val page = controller.listProductPublishes(shopCode = "MEDUSA", spuCode = "SPU-1", status = ProductPublishRecordStatus.SUCCESS).data!!
        assertThat(page.content).hasSize(2)
    }

    @Test
    fun `in-memory and jpa repository adapters satisfy basic CRUD and search`() {
        val inMem = InMemoryProductPublishRecordRepository()
        val saved = inMem.save(ProductPublishRecord().apply {
            publishRequestId = "R-1"
            shopCode = "MEDUSA"
            spuCode = "SPU-1"
            status = ProductPublishRecordStatus.SUCCESS
        })
        assertThat(inMem.findById(saved.id!!)).isNotNull
        assertThat(inMem.findAll()).hasSize(1)
        assertThat(inMem.findAll(PageRequest.of(0, 10)).content).hasSize(1)
        assertThat(inMem.deleteById(saved.id!!)).isTrue()
        assertThat(inMem.deleteById(999L)).isFalse()

        val inner = Mockito.mock(JpaProductPublishRecordInner::class.java)
        val adapter = JpaProductPublishRecordRepositoryAdapter(inner)
        val entity = ProductPublishRecord().apply {
            id = 5L
            publishRequestId = "R-5"
            shopCode = "MEDUSA"
            spuCode = "SPU-5"
        }
        val pageable = PageRequest.of(0, 10)
        Mockito.`when`(inner.save(entity)).thenReturn(entity)
        Mockito.`when`(inner.findById(5L)).thenReturn(Optional.of(entity))
        Mockito.`when`(inner.findAll()).thenReturn(listOf(entity))
        Mockito.`when`(inner.findAll(pageable)).thenReturn(PageImpl(listOf(entity)))
        Mockito.`when`(inner.existsById(5L)).thenReturn(true)
        Mockito.`when`(inner.existsById(6L)).thenReturn(false)
        Mockito.`when`(inner.findByPublishRequestId("R-5")).thenReturn(entity)
        Mockito.`when`(inner.search("MEDUSA", "SPU-5", ProductPublishRecordStatus.SUCCESS, pageable))
            .thenReturn(PageImpl(listOf(entity)))

        assertThat(adapter.save(entity)).isSameAs(entity)
        assertThat(adapter.findById(5L)).isSameAs(entity)
        assertThat(adapter.findAll()).hasSize(1)
        assertThat(adapter.findAll(pageable).content).hasSize(1)
        assertThat(adapter.deleteById(5L)).isTrue()
        assertThat(adapter.deleteById(6L)).isFalse()
        assertThat(adapter.findByPublishRequestId(" R-5 ")).isSameAs(entity)
        assertThat(adapter.search(" medusa ", " SPU-5 ", ProductPublishRecordStatus.SUCCESS, pageable).content).hasSize(1)
    }
}
