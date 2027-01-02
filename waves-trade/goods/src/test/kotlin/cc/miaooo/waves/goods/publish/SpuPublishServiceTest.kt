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
import cc.miaooo.waves.goods.publish.dto.PublishOptionDto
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

    @Test
    fun `syncSkus refreshes options and variants from SKU master data while preserving draft fields and blocks while PUBLISHING`() {
        spuRepo.save(Spu().apply { spuCode = "SPU-SYNC"; name = "Lamp"; status = 1 })
        val sku1 = skuRepo.save(
            Sku().apply {
                spuCode = "SPU-SYNC"
                skuCode = "LAMP-1"
                name = "Lamp Short"
                price = BigDecimal("49.00")
                status = 1
            },
        )
        val sku2 = skuRepo.save(
            Sku().apply {
                spuCode = "SPU-SYNC"
                skuCode = "LAMP-2"
                name = "Lamp Tall"
                price = BigDecimal("59.00")
                status = 1
            },
        )

        // Initially both SKUs lack attributes -> Default: Default duplicate
        val draft = service.prepare("SPU-SYNC", "MEDUSA")
        val initialPrecheck = service.precheck(
            draft.id!!,
            PrecheckChannelSnapshot(
                reachable = true,
                adapterEnabled = true,
                enabledSalesChannelIds = listOf("sc_default"),
                validShippingProfileIds = listOf("sp_default"),
                regionCurrencyCodes = listOf("USD"),
            ),
        )
        assertThat(initialPrecheck.issues.map { it.code }).contains("OPTION_COMBINATION_DUPLICATE")

        // Customize draft fields including prices, platformSku, allowBackorder, barcode, selected, and externalVariantId
        service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "Custom Lamp Title",
                handle = "custom-lamp",
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                options = draft.options,
                variants = draft.variants.mapIndexed { idx, v ->
                    v.copy(
                        platformSku = "EXT-${v.skuCode}",
                        selected = true,
                        allowBackorder = idx == 0,
                        barcode = if (idx == 0) "BC-001" else null,
                        prices = listOf(PublishPriceDto("usd", BigDecimal(if (idx == 0) "55.00" else "65.00"))),
                        externalVariantId = if (idx == 0) "var_ext_1" else null,
                    )
                },
            ),
        )

        // Update SKU attributes and add a 3rd SKU
        sku1.attributes = mutableListOf(AttributeTriple("HEIGHT", "高度", "10cm", "cm", AttributeValueType.TEXT))
        skuRepo.save(sku1)
        sku2.attributes = mutableListOf(AttributeTriple("HEIGHT", "高度", "20cm", "cm", AttributeValueType.TEXT))
        skuRepo.save(sku2)
        skuRepo.save(
            Sku().apply {
                spuCode = "SPU-SYNC"
                skuCode = "LAMP-3"
                name = "Lamp XL"
                price = BigDecimal("79.00")
                status = 1
                attributes = mutableListOf(AttributeTriple("HEIGHT", "高度", "30cm", "cm", AttributeValueType.TEXT))
            },
        )

        val synced = controller.syncSkus(draft.id!!).data!!
        assertThat(synced.title).isEqualTo("Custom Lamp Title")
        assertThat(synced.options).containsExactly(PublishOptionDto("高度", listOf("10cm", "20cm", "30cm")))
        assertThat(synced.variants).hasSize(3)

        val v1 = synced.variants.first { it.skuCode == "LAMP-1" }
        assertThat(v1.platformSku).isEqualTo("EXT-LAMP-1")
        assertThat(v1.variantTitle).isEqualTo("10cm")
        assertThat(v1.options).containsExactlyEntriesOf(mapOf("高度" to "10cm"))
        assertThat(v1.prices).containsExactly(PublishPriceDto("usd", BigDecimal("55.00")))
        assertThat(v1.allowBackorder).isTrue()
        assertThat(v1.barcode).isEqualTo("BC-001")
        assertThat(v1.selected).isTrue()
        assertThat(v1.externalVariantId).isEqualTo("var_ext_1")

        val v2 = synced.variants.first { it.skuCode == "LAMP-2" }
        assertThat(v2.platformSku).isEqualTo("EXT-LAMP-2")
        assertThat(v2.variantTitle).isEqualTo("20cm")
        assertThat(v2.options).containsExactlyEntriesOf(mapOf("高度" to "20cm"))
        assertThat(v2.prices).containsExactly(PublishPriceDto("usd", BigDecimal("65.00")))

        val v3 = synced.variants.first { it.skuCode == "LAMP-3" }
        assertThat(v3.platformSku).isEqualTo("LAMP-3")
        assertThat(v3.variantTitle).isEqualTo("30cm")
        assertThat(v3.options).containsExactlyEntriesOf(mapOf("高度" to "30cm"))
        assertThat(v3.prices).containsExactly(PublishPriceDto("usd", BigDecimal("79.00")))
        assertThat(v3.selected).isTrue()

        val afterPrecheck = service.precheck(
            draft.id!!,
            PrecheckChannelSnapshot(
                reachable = true,
                adapterEnabled = true,
                enabledSalesChannelIds = listOf("sc_default"),
                validShippingProfileIds = listOf("sp_default"),
                regionCurrencyCodes = listOf("USD"),
            ),
        )
        assertThat(afterPrecheck.issues.map { it.code }).doesNotContain("OPTION_COMBINATION_DUPLICATE")
        assertThat(afterPrecheck.publishable).isTrue()

        // Cannot syncSkus while PUBLISHING
        service.publish(
            draft.id!!,
            PrecheckChannelSnapshot(
                reachable = true,
                adapterEnabled = true,
                enabledSalesChannelIds = listOf("sc_default"),
                validShippingProfileIds = listOf("sp_default"),
                regionCurrencyCodes = listOf("USD"),
            ),
        )
        assertThatThrownBy { controller.syncSkus(draft.id!!) }
            .isInstanceOf(BusinessException::class.java)
            .matches { (it as BusinessException).code == BusinessException.SPU_LISTING_STATUS_INVALID }
    }

    @Test
    fun `saveDraft normalizes custom options and removes stale keys while deriving variantTitle`() {
        seedSpuWithTwoSkus("SPU-CUSTOM")
        val draft = service.prepare("SPU-CUSTOM", "MEDUSA")

        val saved = service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "Custom Options Tee",
                handle = "custom-options-tee",
                options = listOf(
                    PublishOptionDto("  Style ", listOf("Classic", " ", "Classic")),
                    PublishOptionDto("style", listOf("DuplicateIgnored")),
                    PublishOptionDto("   ", listOf("EmptyTitleIgnored")),
                ),
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                variants = listOf(
                    PublishVariantDto(
                        skuCode = "TEE-BLK-S",
                        platformSku = "TEE-BLK-S",
                        variantTitle = "  ",
                        selected = true,
                        options = mapOf("Color" to "Black", "style" to "Slim"),
                        prices = listOf(PublishPriceDto("USD", BigDecimal("29.50"))),
                    ),
                    PublishVariantDto(
                        skuCode = "TEE-BLK-M",
                        platformSku = "TEE-BLK-M",
                        variantTitle = "",
                        selected = true,
                        options = mapOf("Style" to "Relaxed", "Size" to "M"),
                        prices = listOf(PublishPriceDto("USD", BigDecimal("31.00"))),
                    ),
                ),
            ),
        )

        assertThat(saved.options).containsExactly(
            PublishOptionDto("Style", listOf("Classic", "Slim", "Relaxed")),
        )
        val v1 = saved.variants.first { it.skuCode == "TEE-BLK-S" }
        assertThat(v1.options).containsExactlyEntriesOf(mapOf("Style" to "Slim"))
        assertThat(v1.variantTitle).isEqualTo("Slim")
        val v2 = saved.variants.first { it.skuCode == "TEE-BLK-M" }
        assertThat(v2.options).containsExactlyEntriesOf(mapOf("Style" to "Relaxed"))
        assertThat(v2.variantTitle).isEqualTo("Relaxed")
    }

    @Test
    fun `precheck blocks duplicate option titles and multi-variant without options but allows single variant`() {
        seedSpuWithTwoSkus("SPU-OPT-CHECK")
        val draft = service.prepare("SPU-OPT-CHECK", "MEDUSA")

        // Direct entity write to simulate duplicate option titles bypassing saveDraft normalization
        val entity = listingRepo.findById(draft.id!!)!!
        entity.optionsJson = """[{"title":"Color","values":["Black"]},{"title":"color","values":["White"]}]"""
        entity.channelConfigJson = """{"salesChannelIds":["sc_default"],"shippingProfileId":"sp_default"}"""
        listingRepo.save(entity)

        val dupCheck = service.precheck(draft.id!!, readySnapshot())
        assertThat(dupCheck.publishable).isFalse()
        assertThat(dupCheck.issues.map { it.code }).contains("OPTION_TITLE_DUPLICATE")

        // Multi-variant with empty options -> blocked
        service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "No Opt Tee",
                handle = "no-opt-tee",
                options = emptyList(),
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                variants = draft.variants.map {
                    it.copy(
                        selected = true,
                        options = emptyMap(),
                        prices = listOf(PublishPriceDto("usd", BigDecimal("29.50"))),
                    )
                },
            ),
        )
        val multiCheck = service.precheck(draft.id!!, readySnapshot())
        assertThat(multiCheck.publishable).isFalse()
        assertThat(multiCheck.issues.map { it.code }).contains("OPTIONS_REQUIRED_FOR_MULTI_VARIANT")

        // Single variant with empty options -> allowed
        service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "Single Opt Tee",
                handle = "single-opt-tee",
                options = emptyList(),
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                variants = listOf(
                    draft.variants.first().copy(
                        selected = true,
                        options = emptyMap(),
                        prices = listOf(PublishPriceDto("usd", BigDecimal("29.50"))),
                    ),
                ),
            ),
        )
        val singleCheck = service.precheck(draft.id!!, readySnapshot())
        assertThat(singleCheck.publishable).isTrue()
        assertThat(singleCheck.issues.map { it.code }).doesNotContain("OPTIONS_REQUIRED_FOR_MULTI_VARIANT")
    }

    @Test
    fun `removed variant can be re-added to draft and pass precheck`() {
        seedSpuWithTwoSkus("SPU-READD")
        val draft = service.prepare("SPU-READD", "MEDUSA")
        val firstOnly = listOf(
            draft.variants[0].copy(prices = listOf(PublishPriceDto("usd", BigDecimal("29.50")))),
        )
        val afterRemove = service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "Readd Tee",
                handle = "readd-tee",
                options = draft.options,
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                variants = firstOnly,
            ),
        )
        assertThat(afterRemove.variants.map { it.skuCode }).containsExactly("TEE-BLK-S")

        val reAdded = service.saveDraft(
            draft.id!!,
            SaveSpuListingRequest(
                title = "Readd Tee",
                handle = "readd-tee",
                options = draft.options,
                channelConfig = afterRemove.channelConfig,
                variants = firstOnly + draft.variants[1].copy(
                    prices = listOf(PublishPriceDto("usd", BigDecimal("31.00"))),
                ),
            ),
        )
        assertThat(reAdded.variants.map { it.skuCode }).containsExactly("TEE-BLK-S", "TEE-BLK-M")
        assertThat(service.precheck(draft.id!!, readySnapshot()).publishable).isTrue()
    }

    @Test
    fun `relative asset paths resolve against requestOrigin during prepare precheck and publish`() {
        val spu = seedSpuWithTwoSkus("SPU-REL-IMG")
        spu.images = "/storage/waves-dev-public/main.png,/api/base/assets/public/AST-2"
        spuRepo.save(spu)

        val origin = "http://dev.waves.local:30081"
        val prepared = service.prepare("SPU-REL-IMG", "MEDUSA", requestOrigin = origin)
        assertThat(prepared.thumbnailUrl).isEqualTo("$origin/storage/waves-dev-public/main.png")
        assertThat(prepared.imageUrls).containsExactly(
            "$origin/storage/waves-dev-public/main.png",
            "$origin/api/base/assets/public/AST-2",
        )

        // Simulate legacy listing storing relative paths directly
        val savedLegacy = service.saveDraft(
            prepared.id!!,
            SaveSpuListingRequest(
                title = "Legacy Relative Img",
                handle = "legacy-rel-img",
                thumbnailUrl = "/storage/waves-dev-public/main.png",
                imageUrls = listOf("/storage/waves-dev-public/main.png", "/api/base/assets/public/AST-2"),
                options = prepared.options,
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                variants = prepared.variants.map {
                    it.copy(prices = listOf(PublishPriceDto("usd", BigDecimal("29.50"))))
                },
            ),
            requestOrigin = null,
        )
        // Without requestOrigin, relative paths still fail strict http(s) precheck
        assertThat(service.precheck(savedLegacy.id!!, readySnapshot(), requestOrigin = null).issues.map { it.code })
            .contains("IMAGE_URL_INVALID")

        // With requestOrigin, relative paths pass precheck and publish normalized absolute URLs
        val precheck = service.precheck(savedLegacy.id!!, readySnapshot(), requestOrigin = origin)
        assertThat(precheck.publishable).isTrue()
        assertThat(precheck.issues.map { it.code }).doesNotContain("IMAGE_URL_INVALID")

        val published = service.publish(savedLegacy.id!!, readySnapshot(), requestOrigin = origin)
        assertThat(published.thumbnailUrl).isEqualTo("$origin/storage/waves-dev-public/main.png")
        assertThat(published.imageUrls).containsExactly(
            "$origin/storage/waves-dev-public/main.png",
            "$origin/api/base/assets/public/AST-2",
        )
        val publishEvent = publishedEvents.filterIsInstance<GoodsPublishRequested>().last()
        assertThat(publishEvent.payload.thumbnailUrl).isEqualTo("$origin/storage/waves-dev-public/main.png")
        assertThat(publishEvent.payload.imageUrls).containsExactly(
            "$origin/storage/waves-dev-public/main.png",
            "$origin/api/base/assets/public/AST-2",
        )

        // Truly invalid non-path URLs remain blocked even with requestOrigin (on a fresh draft listing)
        seedSpuWithTwoSkus("SPU-INVALID-IMG")
        val invalidPrepared = service.prepare("SPU-INVALID-IMG", "MEDUSA", requestOrigin = origin)
        val invalidListing = service.saveDraft(
            invalidPrepared.id!!,
            SaveSpuListingRequest(
                title = "Invalid Img",
                handle = "invalid-img",
                imageUrls = listOf("ftp://bad.example/a.png"),
                options = invalidPrepared.options,
                channelConfig = PublishChannelConfigDto(
                    salesChannelIds = listOf("sc_default"),
                    shippingProfileId = "sp_default",
                ),
                variants = invalidPrepared.variants.map {
                    it.copy(prices = listOf(PublishPriceDto("usd", BigDecimal("29.50"))))
                },
            ),
            requestOrigin = origin,
        )
        assertThat(service.precheck(invalidListing.id!!, readySnapshot(), requestOrigin = origin).issues.map { it.code })
            .contains("IMAGE_URL_INVALID")
    }
}
