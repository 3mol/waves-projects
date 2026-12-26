package cc.miaooo.waves.goods.publish

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.GoodsPublishCompleted
import cc.miaooo.waves.common.event.GoodsPublishCompletedPayload
import cc.miaooo.waves.common.event.GoodsPublishRequested
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantResultPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.entity.AttributeTriple
import cc.miaooo.waves.goods.entity.Goods
import cc.miaooo.waves.goods.entity.Sku
import cc.miaooo.waves.goods.entity.Spu
import cc.miaooo.waves.goods.publish.dto.PrecheckChannelSnapshot
import cc.miaooo.waves.goods.publish.dto.PrecheckSpuListingRequest
import cc.miaooo.waves.goods.publish.dto.PublishChannelConfigDto
import cc.miaooo.waves.goods.publish.dto.PublishPriceDto
import cc.miaooo.waves.goods.publish.dto.PublishVariantDto
import cc.miaooo.waves.goods.publish.dto.SaveSpuListingRequest
import cc.miaooo.waves.goods.publish.entity.SpuChannelListing
import cc.miaooo.waves.goods.publish.entity.SpuPublishLog
import cc.miaooo.waves.goods.publish.repository.InMemorySpuChannelListingRepository
import cc.miaooo.waves.goods.publish.repository.InMemorySpuPublishLogRepository
import cc.miaooo.waves.goods.publish.repository.jpa.JpaSpuChannelListingInner
import cc.miaooo.waves.goods.publish.repository.jpa.JpaSpuChannelListingRepositoryAdapter
import cc.miaooo.waves.goods.publish.repository.jpa.JpaSpuPublishLogInner
import cc.miaooo.waves.goods.publish.repository.jpa.JpaSpuPublishLogRepositoryAdapter
import cc.miaooo.waves.goods.repository.InMemoryAttributeDefRepository
import cc.miaooo.waves.goods.repository.InMemoryAttributeGroupRepository
import cc.miaooo.waves.goods.repository.InMemoryGoodsRepository
import cc.miaooo.waves.goods.repository.InMemorySkuRepository
import cc.miaooo.waves.goods.repository.InMemorySpuRepository
import cc.miaooo.waves.goods.service.AttributeDefService
import cc.miaooo.waves.goods.service.AttributeGroupService
import cc.miaooo.waves.goods.service.GoodsService
import cc.miaooo.waves.goods.service.NoOpGoodsBaseShopValidator
import cc.miaooo.waves.goods.service.SkuService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Optional

class SpuPublishServiceTest {

    private lateinit var listingRepo: InMemorySpuChannelListingRepository
    private lateinit var logRepo: InMemorySpuPublishLogRepository
    private lateinit var spuRepo: InMemorySpuRepository
    private lateinit var skuRepo: InMemorySkuRepository
    private lateinit var goodsRepo: InMemoryGoodsRepository
    private lateinit var goodsService: GoodsService
    private lateinit var service: SpuPublishService
    private lateinit var controller: SpuPublishController
    private val publishedEvents = mutableListOf<DomainEvent<*, *>>()
    private val fixedClock = Clock.fixed(Instant.parse("2026-12-26T14:00:00Z"), ZoneOffset.UTC)

    private val eventPublisher = object : EventPublisher {
        override val isTransactional: Boolean = true
        override fun publish(event: DomainEvent<*, *>) {
            publishedEvents.add(event)
        }
    }

    @BeforeEach
    fun setUp() {
        listingRepo = InMemorySpuChannelListingRepository()
        logRepo = InMemorySpuPublishLogRepository()
        spuRepo = InMemorySpuRepository()
        skuRepo = InMemorySkuRepository()
        goodsRepo = InMemoryGoodsRepository()
        val attrDefSvc = AttributeDefService(InMemoryAttributeDefRepository())
        val attrGroupSvc = AttributeGroupService(InMemoryAttributeGroupRepository(), attrDefSvc)
        val skuSvc = SkuService(skuRepo, attrDefSvc, attrGroupSvc)
        goodsService = GoodsService(goodsRepo, attrDefSvc, attrGroupSvc, skuSvc, NoOpGoodsBaseShopValidator, eventPublisher)
        service = SpuPublishService(listingRepo, logRepo, spuRepo, skuRepo, goodsRepo, goodsService, eventPublisher, clock = fixedClock)
        controller = SpuPublishController(service)
        publishedEvents.clear()
    }

    private fun seedSpuWithTwoSkus(spuCode: String = "SPU-TEE-1"): Spu {
        val spu = spuRepo.save(
            Spu().apply {
                this.spuCode = spuCode
                this.name = "Classic Tee"
                this.description = "Soft cotton tee"
                this.brand = "Waves"
                this.categoryCode = "CAT-TOP"
                this.images = "https://img.example/1.png,https://img.example/2.png"
                this.status = 1
            },
        )
        skuRepo.save(
            Sku().apply {
                this.spuCode = spuCode
                this.skuCode = "TEE-BLK-S"
                this.name = "Tee Black S"
                this.price = BigDecimal("29.50")
                this.status = 1
                this.attributes = mutableListOf(
                    AttributeTriple("COLOR", "Color", "Black", "", AttributeValueType.ENUM),
                    AttributeTriple("SIZE", "Size", "S", "", AttributeValueType.ENUM),
                )
            },
        )
        skuRepo.save(
            Sku().apply {
                this.spuCode = spuCode
                this.skuCode = "TEE-BLK-M"
                this.name = "Tee Black M"
                this.price = BigDecimal("29.50")
                this.status = 1
                this.attributes = mutableListOf(
                    AttributeTriple("COLOR", "Color", "Black", "", AttributeValueType.ENUM),
                    AttributeTriple("SIZE", "Size", "M", "", AttributeValueType.ENUM),
                )
            },
        )
        return spu
    }

    private fun readySnapshot() = PrecheckChannelSnapshot(
        reachable = true,
        adapterEnabled = true,
        enabledSalesChannelIds = listOf("sc_default"),
        validShippingProfileIds = listOf("sp_default"),
        regionCurrencyCodes = listOf("EUR", "USD"),
        sellableStockBySku = mapOf("TEE-BLK-S" to 10, "TEE-BLK-M" to 0),
    )

    @Test
    fun `prepare auto-prefills multi-sku options and single-sku Default fallback and reuses existing draft`() {
        seedSpuWithTwoSkus("SPU-TEE-1")
        val draft = controller.prepare("SPU-TEE-1", "medusa").data!!
        assertThat(draft.shopCode).isEqualTo("MEDUSA")
        assertThat(draft.publishStatus).isEqualTo(SpuPublishStatus.DRAFT)
        assertThat(draft.handle).isEqualTo("waves-medusa-spu-tee-1")
        assertThat(draft.imageUrls).hasSize(2)
        assertThat(draft.thumbnailUrl).isEqualTo("https://img.example/1.png")
        assertThat(draft.options.map { it.title }).containsExactly("Color", "Size")
        assertThat(draft.variants).hasSize(2)

        // Reuse existing draft
        val reused = service.prepare("SPU-TEE-1", "MEDUSA")
        assertThat(reused.id).isEqualTo(draft.id)

        // Single SKU without attributes falls back to Default option
        spuRepo.save(Spu().apply { spuCode = "SPU-SINGLE"; name = "Mug"; status = 1 })
        skuRepo.save(Sku().apply { spuCode = "SPU-SINGLE"; skuCode = "MUG-1"; name = "White Mug"; price = BigDecimal("12.00"); status = 1 })
        val singleDraft = service.prepare("SPU-SINGLE", "MEDUSA")
        assertThat(singleDraft.options.single().title).isEqualTo("Default")
        assertThat(singleDraft.variants.single().options).containsEntry("Default", "Default")

        // Missing SPU throws SPU_NOT_FOUND
        assertThatThrownBy { service.prepare("SPU-MISSING", "MEDUSA") }
            .isInstanceOf(BusinessException::class.java)
            .matches { (it as BusinessException).code == BusinessException.SPU_NOT_FOUND }
    }

    @Test
    fun `precheck enforces form basics 5 channel integration rules and zero-stock warning without jumpAnchor`() {
        seedSpuWithTwoSkus("SPU-TEE-1")
        val draft = service.prepare("SPU-TEE-1", "MEDUSA")

        // Occupy TEE-BLK-S in goods table under a different internal SKU
        goodsRepo.save(
            Goods().apply {
                shopCode = "MEDUSA"
                platformSku = "TEE-BLK-S"
                relatedSkuCode = "OTHER-SKU"
                salesId = "prod_old"
                name = "Old"
                salesPlatform = "INDEPENDENT"
                salesStatus = SalesStatus.ON_SALE
            },
        )

        val brokenSave = controller.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "",
                handle = "BAD HANDLE!",
                imageUrls = listOf("ftp://bad-url"),
                options = draft.options,
                channelConfig = PublishChannelConfigDto(salesChannelIds = emptyList(), shippingProfileId = ""),
                variants = listOf(
                    PublishVariantDto(
                        skuCode = "TEE-BLK-S",
                        platformSku = "TEE-BLK-S",
                        variantTitle = "Black / S",
                        selected = true,
                        options = mapOf("Color" to "Black", "Size" to "S"),
                        prices = listOf(PublishPriceDto("jpy", BigDecimal("1000"))),
                    ),
                    PublishVariantDto(
                        skuCode = "TEE-BLK-M",
                        platformSku = "TEE-BLK-M",
                        variantTitle = "Black / M",
                        selected = true,
                        options = mapOf("Color" to "Black", "Size" to "S"),
                        prices = listOf(PublishPriceDto("usd", BigDecimal("29.50"))),
                    ),
                ),
            ),
        ).data!!

        val badCheck = controller.precheck(
            brokenSave.id!!,
            PrecheckSpuListingRequest(
                channelSnapshot = PrecheckChannelSnapshot(
                    reachable = false,
                    adapterEnabled = false,
                    enabledSalesChannelIds = listOf("sc_default"),
                    validShippingProfileIds = listOf("sp_default"),
                    regionCurrencyCodes = listOf("EUR", "USD"),
                    sellableStockBySku = mapOf("TEE-BLK-M" to 0),
                ),
            ),
        ).data!!

        assertThat(badCheck.publishable).isFalse()
        assertThat(badCheck.issues.map { it.code }).contains(
            "TITLE_REQUIRED",
            "HANDLE_INVALID",
            "IMAGE_URL_INVALID",
            "CHANNEL_READY",
            "SALES_CHANNEL_REQUIRED",
            "SHIPPING_PROFILE_REQUIRED",
            "PLATFORM_SKU_CONFLICT",
            "OPTION_COMBINATION_DUPLICATE",
            "PRICE_CURRENCY_REQUIRED",
            "SELLABLE_STOCK_ZERO",
        )
        assertThatThrownBy { controller.publish(draft.id!!, PrecheckSpuListingRequest(readySnapshot())) }
            .isInstanceOf(BusinessException::class.java)
            .matches { (it as BusinessException).code == BusinessException.SPU_LISTING_PRECHECK_FAILED }
    }

    @Test
    fun `publish success failure unpublish callbacks sync goods logs and GoodsListingChanged`() {
        seedSpuWithTwoSkus("SPU-TEE-1")
        val draft = service.prepare("SPU-TEE-1", "MEDUSA")
        service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "Classic Tee",
                subtitle = "Waves",
                handle = "classic-tee",
                description = "Cotton",
                imageUrls = listOf("https://img.example/1.png"),
                options = draft.options,
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                variants = draft.variants.map {
                    it.copy(prices = listOf(PublishPriceDto("USD", BigDecimal("29.50"))))
                },
            ),
        )

        // Cannot unpublish before published
        assertThatThrownBy { controller.unpublish(draft.id!!) }
            .isInstanceOf(BusinessException::class.java)
            .matches { (it as BusinessException).code == BusinessException.SPU_LISTING_STATUS_INVALID }

        // Publish -> PUBLISHING + GoodsPublishRequested
        val publishing = controller.publish(draft.id!!, PrecheckSpuListingRequest(readySnapshot())).data!!
        assertThat(publishing.publishStatus).isEqualTo(SpuPublishStatus.PUBLISHING)
        val reqEvent = publishedEvents.filterIsInstance<GoodsPublishRequested>().single()
        assertThat(reqEvent.payload.action).isEqualTo(PublishAction.CREATE_OR_UPDATE)
        assertThat(reqEvent.payload.variants).hasSize(2)

        // Cannot save/publish while PUBLISHING
        assertThatThrownBy { controller.publish(draft.id!!, PrecheckSpuListingRequest(readySnapshot())) }
            .isInstanceOf(BusinessException::class.java)

        // Failure callback -> PUBLISH_FAILED + step logs
        val consumer = GoodsPublishCompletedConsumer(service)
        consumer.onPublishCompleted(
            GoodsPublishCompleted(
                aggregateId = "MEDUSA:SPU-TEE-1",
                payload = GoodsPublishCompletedPayload(
                    publishRequestId = reqEvent.payload.publishRequestId,
                    listingId = draft.id!!,
                    spuCode = "SPU-TEE-1",
                    shopCode = "MEDUSA",
                    action = PublishAction.CREATE_OR_UPDATE,
                    success = false,
                    errorCode = "HTTP_400",
                    errorSummary = "SKU conflict",
                    stepLogs = listOf(PublishStepLog("CREATE", "创建商品", "FAILED", 120L, 400, "conflict", "{}")),
                ),
            ),
        )
        val failed = controller.getById(draft.id!!).data!!
        assertThat(failed.publishStatus).isEqualTo(SpuPublishStatus.PUBLISH_FAILED)
        assertThat(failed.lastErrorCode).isEqualTo("HTTP_400")
        assertThat(controller.listLogs(draft.id!!).data!!.single().stepLogs).hasSize(1)

        // Re-publish and receive SUCCESS callback -> backfills external IDs + upserts goods + emits GoodsListingChanged
        publishedEvents.clear()
        val republished = service.publish(draft.id!!, readySnapshot())
        val reqEvent2 = publishedEvents.filterIsInstance<GoodsPublishRequested>().single()
        publishedEvents.clear()
        service.handlePublishCompleted(
            GoodsPublishCompleted(
                aggregateId = "MEDUSA:SPU-TEE-1",
                payload = GoodsPublishCompletedPayload(
                    publishRequestId = reqEvent2.payload.publishRequestId,
                    listingId = republished.id!!,
                    spuCode = "SPU-TEE-1",
                    shopCode = "MEDUSA",
                    action = PublishAction.CREATE_OR_UPDATE,
                    success = true,
                    externalProductId = "prod_med_1",
                    variantResults = listOf(
                        PublishVariantResultPayload("TEE-BLK-S", "TEE-BLK-S", "var_s"),
                        PublishVariantResultPayload("TEE-BLK-M", "TEE-BLK-M", "var_m"),
                    ),
                ),
            ),
        )
        val published = service.getById(draft.id!!)
        assertThat(published.publishStatus).isEqualTo(SpuPublishStatus.PUBLISHED)
        assertThat(published.externalProductId).isEqualTo("prod_med_1")
        assertThat(published.variants.map { it.externalVariantId }).containsExactly("var_s", "var_m")
        assertThat(goodsRepo.findByShopCodeAndPlatformSku("MEDUSA", "TEE-BLK-S")?.salesStatus).isEqualTo(SalesStatus.ON_SALE)
        assertThat(publishedEvents.filterIsInstance<GoodsListingChanged>()).hasSize(2)

        // Save draft preserves existing externalVariantId
        val updatedDraft = service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "Classic Tee v2",
                handle = "classic-tee",
                options = published.options,
                channelConfig = published.channelConfig,
                variants = published.variants.map { it.copy(externalVariantId = null) },
            ),
        )
        assertThat(updatedDraft.variants.map { it.externalVariantId }).containsExactly("var_s", "var_m")

        // Unpublish -> UNPUBLISHED + goods OFF_SALE
        publishedEvents.clear()
        controller.unpublish(draft.id!!)
        val unpubReq = publishedEvents.filterIsInstance<GoodsPublishRequested>().single()
        assertThat(unpubReq.payload.action).isEqualTo(PublishAction.UNPUBLISH)
        service.handlePublishCompleted(
            GoodsPublishCompleted(
                aggregateId = "MEDUSA:SPU-TEE-1",
                payload = GoodsPublishCompletedPayload(
                    publishRequestId = unpubReq.payload.publishRequestId,
                    listingId = draft.id!!,
                    spuCode = "SPU-TEE-1",
                    shopCode = "MEDUSA",
                    action = PublishAction.UNPUBLISH,
                    success = true,
                    externalProductId = "prod_med_1",
                ),
            ),
        )
        assertThat(service.getById(draft.id!!).publishStatus).isEqualTo(SpuPublishStatus.UNPUBLISHED)
        assertThat(goodsRepo.findByShopCodeAndPlatformSku("MEDUSA", "TEE-BLK-S")?.salesStatus).isEqualTo(SalesStatus.OFF_SALE)

        assertThat(controller.list(shopCode = "MEDUSA").data!!.total).isEqualTo(1L)
    }

    @Test
    fun `JPA adapters delegate CRUD and search cleanly`() {
        val pageable = PageRequest.of(0, 10)
        val lInner = Mockito.mock(JpaSpuChannelListingInner::class.java)
        val lAdapter = JpaSpuChannelListingRepositoryAdapter(lInner)
        val l = SpuChannelListing().apply { id = 1L; spuCode = "SPU-1"; shopCode = "MEDUSA" }
        Mockito.`when`(lInner.save(l)).thenReturn(l)
        Mockito.`when`(lInner.findById(1L)).thenReturn(Optional.of(l))
        Mockito.`when`(lInner.findAll()).thenReturn(listOf(l))
        Mockito.`when`(lInner.findAll(pageable)).thenReturn(PageImpl(listOf(l), pageable, 1))
        Mockito.`when`(lInner.existsById(1L)).thenReturn(true)
        Mockito.`when`(lInner.findBySpuCodeAndShopCode("SPU-1", "MEDUSA")).thenReturn(l)
        Mockito.`when`(lInner.search("MEDUSA", null, null, pageable)).thenReturn(PageImpl(listOf(l), pageable, 1))

        assertThat(lAdapter.save(l)).isSameAs(l)
        assertThat(lAdapter.findById(1L)).isSameAs(l)
        assertThat(lAdapter.findAll()).containsExactly(l)
        assertThat(lAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(lAdapter.findBySpuCodeAndShopCode(" SPU-1 ", " medusa ")).isSameAs(l)
        assertThat(lAdapter.search(" medusa ", " ", null, pageable).totalElements).isEqualTo(1)
        assertThat(lAdapter.deleteById(1L)).isTrue()

        val logInner = Mockito.mock(JpaSpuPublishLogInner::class.java)
        val logAdapter = JpaSpuPublishLogRepositoryAdapter(logInner)
        val log = SpuPublishLog().apply { id = 2L; listingId = 1L; publishRequestId = "REQ-1"; startedAt = LocalDateTime.now(fixedClock) }
        Mockito.`when`(logInner.save(log)).thenReturn(log)
        Mockito.`when`(logInner.findById(2L)).thenReturn(Optional.of(log))
        Mockito.`when`(logInner.findAll()).thenReturn(listOf(log))
        Mockito.`when`(logInner.findAll(pageable)).thenReturn(PageImpl(listOf(log), pageable, 1))
        Mockito.`when`(logInner.existsById(2L)).thenReturn(false)
        Mockito.`when`(logInner.findByPublishRequestId("REQ-1")).thenReturn(log)
        Mockito.`when`(logInner.findByListingIdOrderByStartedAtDesc(1L)).thenReturn(listOf(log))

        assertThat(logAdapter.save(log)).isSameAs(log)
        assertThat(logAdapter.findById(2L)).isSameAs(log)
        assertThat(logAdapter.findAll()).containsExactly(log)
        assertThat(logAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(logAdapter.findByPublishRequestId(" REQ-1 ")).isSameAs(log)
        assertThat(logAdapter.listByListingId(1L)).containsExactly(log)
        assertThat(logAdapter.deleteById(2L)).isFalse()
    }
}
