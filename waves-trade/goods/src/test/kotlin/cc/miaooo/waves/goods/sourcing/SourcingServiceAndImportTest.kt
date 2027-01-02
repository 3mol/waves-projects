package cc.miaooo.waves.goods.sourcing

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SourcingDraftImported
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.publish.SpuPublishService
import cc.miaooo.waves.goods.publish.repository.InMemorySpuChannelListingRepository
import cc.miaooo.waves.goods.publish.repository.InMemorySpuPublishLogRepository
import cc.miaooo.waves.goods.repository.InMemoryAttributeDefRepository
import cc.miaooo.waves.goods.repository.InMemoryAttributeGroupRepository
import cc.miaooo.waves.goods.repository.InMemoryCategoryRepository
import cc.miaooo.waves.goods.repository.InMemoryGoodsRepository
import cc.miaooo.waves.goods.repository.InMemorySkuRepository
import cc.miaooo.waves.goods.repository.InMemorySpuRepository
import cc.miaooo.waves.goods.service.AttributeDefService
import cc.miaooo.waves.goods.service.AttributeGroupService
import cc.miaooo.waves.goods.service.CategoryService
import cc.miaooo.waves.goods.service.GoodsService
import cc.miaooo.waves.goods.service.SkuService
import cc.miaooo.waves.goods.service.SpuService
import cc.miaooo.waves.goods.sourcing.config.SourcingProperties
import cc.miaooo.waves.goods.sourcing.dto.CreateSourcingJobRequest
import cc.miaooo.waves.goods.sourcing.dto.SpecMappingDto
import cc.miaooo.waves.goods.sourcing.dto.UpdateSourcingDraftRequest
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import cc.miaooo.waves.goods.sourcing.entity.SpecMappingMode
import cc.miaooo.waves.goods.sourcing.media.HttpRemoteImageFetcher
import cc.miaooo.waves.goods.sourcing.media.LocalMockMediaUploader
import cc.miaooo.waves.goods.sourcing.media.SourcingMediaIngestService
import cc.miaooo.waves.goods.sourcing.provider.Apify1688SourcingProvider
import cc.miaooo.waves.goods.sourcing.provider.Mock1688SourcingProvider
import cc.miaooo.waves.goods.sourcing.repository.InMemorySourcingDraftRepository
import cc.miaooo.waves.goods.sourcing.repository.InMemorySourcingJobRepository
import cc.miaooo.waves.goods.sourcing.service.SourcingDraftService
import cc.miaooo.waves.goods.sourcing.service.SourcingImportService
import cc.miaooo.waves.goods.sourcing.service.SourcingJobService
import cc.miaooo.waves.goods.sourcing.service.SourcingPollWorker
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class SourcingServiceAndImportTest {

    private class Harness {
        val catRepo = InMemoryCategoryRepository()
        val attrDefRepo = InMemoryAttributeDefRepository()
        val attrGroupRepo = InMemoryAttributeGroupRepository()
        val spuRepo = InMemorySpuRepository()
        val skuRepo = InMemorySkuRepository()
        val goodsRepo = InMemoryGoodsRepository()
        val categoryService = CategoryService(catRepo)
        val attributeDefService = AttributeDefService(attrDefRepo)
        val attributeGroupService = AttributeGroupService(attrGroupRepo, attributeDefService)
        val skuService = SkuService(skuRepo, attributeDefService, attributeGroupService)
        val spuService = SpuService(spuRepo, categoryService, attributeDefService, attributeGroupService, skuService)
        val goodsService = GoodsService(goodsRepo, attributeDefService, attributeGroupService, skuService)
        val publishService = SpuPublishService(
            InMemorySpuChannelListingRepository(),
            InMemorySpuPublishLogRepository(),
            spuRepo,
            skuRepo,
            goodsRepo,
            goodsService,
        )

        val sourcingProps = SourcingProperties().apply { media.defaultUploader = LocalMockMediaUploader.CODE }
        val mediaIngest = SourcingMediaIngestService(
            listOf(LocalMockMediaUploader()),
            HttpRemoteImageFetcher(sourcingProps, hostValidator = {}),
            sourcingProps,
        )
        val jobRepo = InMemorySourcingJobRepository()
        val draftRepo = InMemorySourcingDraftRepository()
        val mockProvider = Mock1688SourcingProvider()
        val apifyProvider = Apify1688SourcingProvider(sourcingProps)
        val jobService = SourcingJobService(
            jobRepo,
            draftRepo,
            listOf(apifyProvider, mockProvider),
            mediaIngest,
            sourcingProps,
        )
        val draftService = SourcingDraftService(draftRepo, mediaIngest)
        val publishedEvents = mutableListOf<DomainEvent<*, *>>()
        val eventPublisher = object : EventPublisher {
            override val isTransactional: Boolean = true
            override fun publish(event: DomainEvent<*, *>) {
                publishedEvents.add(event)
            }
        }
        val importService = SourcingImportService(
            draftRepo,
            draftService,
            categoryService,
            attributeDefService,
            spuRepo,
            skuRepo,
            spuService,
            skuService,
            eventPublisher,
        )
    }

    @Test
    fun `mock sourcing creates draft with media collection tag without touching spu or sku until explicit import`() {
        val h = Harness()
        h.categoryService.createCategory(CreateCategoryRequest("CAT-CASE", "手机壳"))

        val providers = h.jobService.listProviders()
        assertThat(providers.providers.map { it.providerCode }).containsExactly("APIFY_1688", "MOCK_1688")
        assertThat(providers.mediaUploaders.map { it.providerCode }).containsExactly("LOCAL_MOCK")

        val job = h.jobService.submitOfferUrlsJob(
            CreateSourcingJobRequest(
                offerUrls = listOf("https://detail.1688.com/offer/1057376718563.html", "992694946005"),
                provider = Mock1688SourcingProvider.CODE,
                translateTo = "en",
            ),
            operatorName = "tester",
        )
        assertThat(job.status).isEqualTo(SourcingJobStatus.SUCCEEDED)
        assertThat(job.succeededCount).isEqualTo(2)
        assertThat(job.resultSummary.items[0].mediaCollectionName).startsWith("1688-1057376718563-")

        // Crucial gate: zero SPU/SKU created before human confirmation
        assertThat(h.spuRepo.findAll()).isEmpty()
        assertThat(h.skuRepo.findAll()).isEmpty()
        assertThat(h.goodsRepo.findAll()).isEmpty()

        val draftCode = "DRF-1688-1057376718563"
        val detail = h.draftService.getDraftDetail(draftCode)
        assertThat(detail.draftStatus).isEqualTo(SourcingDraftStatus.DRAFT)
        assertThat(detail.titleTranslated).isNotBlank()
        assertThat(detail.thumbnailUrl).startsWith("/mock-assets/")
        assertThat(detail.imageUrls).allMatch { it.startsWith("/mock-assets/") }
        assertThat(detail.mediaAssets).isNotEmpty()

        // Human edit: set category, adjust salePrice (x2 + 1), keep first SKU selected
        val updated = h.draftService.updateDraft(
            draftCode,
            UpdateSourcingDraftRequest(
                title = "人工清洗后的磁吸手机壳",
                description = detail.description,
                brand = "WavesBrand",
                targetCategoryCode = "CAT-CASE",
                targetSpuCode = "SPU-CLEAN-001",
                imageUrls = detail.imageUrls,
                specMappings = detail.specMappings,
                skuDrafts = detail.skuDrafts.mapIndexed { idx, s ->
                    s.copy(
                        selected = idx == 0,
                        salePrice = s.costPriceCny.multiply(BigDecimal("2")).add(BigDecimal.ONE),
                    )
                },
            ),
        )
        assertThat(updated.targetCategoryCode).isEqualTo("CAT-CASE")
        assertThat(updated.skuDrafts[0].salePrice).isEqualByComparingTo(BigDecimal("18.00"))

        // Explicit import creates AttributeDefs + SPU + selected SKU (resolving relative asset paths against requestOrigin)
        val origin = "http://dev.waves.local:30081"
        val imported = h.importService.importDraft(draftCode, origin)
        assertThat(imported.spuCode).isEqualTo("SPU-CLEAN-001")
        assertThat(imported.skuCodes).hasSize(1)
        assertThat(imported.createdAttributeCodes).hasSize(2)

        val spu = h.spuService.getSpuByCode("SPU-CLEAN-001")
        assertThat(spu.name).isEqualTo("人工清洗后的磁吸手机壳")
        assertThat(spu.images).contains("$origin/mock-assets/")

        val createdSku = h.skuService.getSkuByCode(imported.skuCodes.first())
        if (detail.skuDrafts[0].imageUrl?.isNotBlank() == true) {
            assertThat(createdSku.images).startsWith("$origin/mock-assets/")
        }

        // SourcingDraftImported domain event carries supplier, tiers, MOQ and SKU cost price
        val importedEvents = h.publishedEvents.filterIsInstance<SourcingDraftImported>()
        assertThat(importedEvents).hasSize(1)
        assertThat(importedEvents[0].payload.spuCode).isEqualTo("SPU-CLEAN-001")
        assertThat(importedEvents[0].payload.skus).hasSize(1)
        assertThat(importedEvents[0].payload.skus[0].skuCode).isEqualTo(imported.skuCodes.first())
        assertThat(importedEvents[0].payload.sourcePlatform).isEqualTo("1688")

        // Seamless integration with existing SpuPublishService.prepare
        val listing = h.publishService.prepare("SPU-CLEAN-001", "MEDUSA", SalesPlatform.INDEPENDENT)
        assertThat(listing.options.map { it.title }).containsExactly("颜色", "尺码")
        assertThat(listing.variants).hasSize(1)
        assertThat(listing.imageUrls).allMatch { it.startsWith("$origin/mock-assets/") }

        // Re-sourcing an IMPORTED draft refreshes raw payload & market price but does NOT overwrite imported title/SPU
        h.jobService.submitOfferUrlsJob(
            CreateSourcingJobRequest(
                offerUrls = listOf("1057376718563"),
                provider = Mock1688SourcingProvider.CODE,
            ),
        )
        val afterResync = h.draftService.getDraftDetail(draftCode)
        assertThat(afterResync.draftStatus).isEqualTo(SourcingDraftStatus.IMPORTED)
        assertThat(afterResync.title).isEqualTo("人工清洗后的磁吸手机壳")
        assertThat(afterResync.importedSpuCode).isEqualTo("SPU-CLEAN-001")

        // Cannot edit, ignore, or re-import an IMPORTED draft
        assertThatThrownBy { h.importService.importDraft(draftCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_DRAFT_STATUS_INVALID)
        assertThatThrownBy { h.draftService.ignoreOrRestoreDraft(draftCode, restore = false) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_DRAFT_STATUS_INVALID)
    }

    @Test
    fun `import enforces blocking validation rules and supports MAP_EXISTING enum attributes`() {
        val h = Harness()
        h.categoryService.createCategory(CreateCategoryRequest("CAT-1", "类目1"))
        h.attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(
                code = "COLOR_ENUM",
                name = "颜色",
                valueType = AttributeValueType.ENUM,
                options = listOf("红色", "蓝色"),
            ),
        )
        h.jobService.submitOfferUrlsJob(
            CreateSourcingJobRequest(offerUrls = listOf("1057376718563"), provider = Mock1688SourcingProvider.CODE),
        )
        val draftCode = "DRF-1688-1057376718563"
        val base = h.draftService.getDraftDetail(draftCode)

        assertThatThrownBy { h.importService.importDraft(draftCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.CATEGORY_NOT_FOUND)

        h.draftService.updateDraft(
            draftCode,
            UpdateSourcingDraftRequest(title = "T", brand = "", targetCategoryCode = "CAT-1", targetSpuCode = "SPU-X", skuDrafts = base.skuDrafts),
        )
        assertThatThrownBy { h.importService.importDraft(draftCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_DRAFT_STATUS_INVALID)

        h.draftService.updateDraft(
            draftCode,
            UpdateSourcingDraftRequest(
                title = "T",
                brand = "B",
                targetCategoryCode = "CAT-1",
                targetSpuCode = "SPU-X",
                skuDrafts = base.skuDrafts.map { it.copy(selected = false) },
            ),
        )
        assertThatThrownBy { h.importService.importDraft(draftCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_DRAFT_STATUS_INVALID)

        h.draftService.updateDraft(
            draftCode,
            UpdateSourcingDraftRequest(
                title = "T",
                brand = "B",
                targetCategoryCode = "CAT-1",
                targetSpuCode = "SPU-X",
                skuDrafts = base.skuDrafts.map { it.copy(selected = true, skuCode = "DUP-SKU") },
            ),
        )
        assertThatThrownBy { h.importService.importDraft(draftCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SKU_CODE_DUPLICATE)

        h.draftService.updateDraft(
            draftCode,
            UpdateSourcingDraftRequest(
                title = "T",
                brand = "B",
                targetCategoryCode = "CAT-1",
                targetSpuCode = "SPU-X",
                skuDrafts = listOf(base.skuDrafts[0].copy(selected = true, salePrice = BigDecimal("-1"))),
            ),
        )
        assertThatThrownBy { h.importService.importDraft(draftCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_DRAFT_STATUS_INVALID)

        h.draftService.updateDraft(
            draftCode,
            UpdateSourcingDraftRequest(
                title = "T",
                brand = "B",
                targetCategoryCode = "CAT-1",
                targetSpuCode = "SPU-X",
                specMappings = listOf(
                    SpecMappingDto(sourceAxisName = "颜色", mode = SpecMappingMode.MAP_EXISTING, targetAttributeCode = "COLOR_ENUM"),
                ),
                skuDrafts = listOf(base.skuDrafts[0].copy(selected = true, specs = mapOf("颜色" to "紫色"))),
            ),
        )
        assertThatThrownBy { h.importService.importDraft(draftCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ATTR_ENUM_VALUE_INVALID)

        val ignored = h.draftService.ignoreOrRestoreDraft(draftCode, restore = false)
        assertThat(ignored.draftStatus).isEqualTo(SourcingDraftStatus.IGNORED)
        val restored = h.draftService.ignoreOrRestoreDraft(draftCode, restore = true)
        assertThat(restored.draftStatus).isEqualTo(SourcingDraftStatus.DRAFT)
        assertThat(h.draftService.retryFailedMedia(draftCode).draftCode).isEqualTo(draftCode)
    }

    @Test
    fun `apify provider follows v2 REST contract with Bearer auth and poll worker completes running job`() {
        val lastAuthHeader = AtomicReference<String>()
        val lastRunBody = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v2/acts/yHe7GnwvfbSjFsGfW/runs") { exchange ->
            lastAuthHeader.set(exchange.requestHeaders.getFirst("Authorization"))
            lastRunBody.set(exchange.requestBody.readAllBytes().decodeToString())
            val resp = """{"data":{"id":"run-1","defaultDatasetId":"ds-1","status":"RUNNING"}}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(201, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/v2/actor-runs/run-1") { exchange ->
            val resp = """{"data":{"id":"run-1","defaultDatasetId":"ds-1","status":"SUCCEEDED","usageTotalUsd":0.002}}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/v2/datasets/ds-1/items") { exchange ->
            val resp = """[{"type":"product","offerId":"555666777","title":"Apify测试商品","price":12.5,"imageUrl":"mock://1688/555666777/main.jpg","skuDetails":[{"skuId":"s1","options":{"颜色":"白"},"price":12.5,"stock":5}]}]""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            val h = Harness()
            h.sourcingProps.apify.baseUrl = "http://127.0.0.1:${server.address.port}"
            h.sourcingProps.apify.token = "secret-token-123"
            h.sourcingProps.pollEnabled = true

            val job = h.jobService.submitOfferUrlsJob(
                CreateSourcingJobRequest(
                    offerUrls = listOf("555666777"),
                    provider = Apify1688SourcingProvider.CODE,
                    mediaUploader = LocalMockMediaUploader.CODE,
                    translateTo = "en",
                ),
            )
            assertThat(job.status).isEqualTo(SourcingJobStatus.RUNNING)
            assertThat(lastAuthHeader.get()).isEqualTo("Bearer secret-token-123")
            assertThat(lastRunBody.get()).contains("\"includeSkuDetails\":true").contains("\"translateTo\":\"en\"")

            val worker = SourcingPollWorker(h.sourcingProps, h.jobService)
            worker.pollTick()

            val finished = h.jobService.getJob(job.jobCode)
            assertThat(finished.status).isEqualTo(SourcingJobStatus.SUCCEEDED)
            assertThat(finished.succeededCount).isEqualTo(1)
            assertThat(finished.estimatedCostUsd).isEqualByComparingTo(BigDecimal("0.002"))
            val draft = h.draftService.listDrafts(null, "Apify", null, null, PageRequest.of(0, 10))
            assertThat(draft.total).isEqualTo(1)
            assertThat(draft.content[0].mediaCollectionName).isEqualTo("1688-555666777-Apify测试商品")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `submit rejects unavailable provider and exceeded url limits`() {
        val h = Harness()
        h.sourcingProps.apify.token = ""
        assertThatThrownBy {
            h.jobService.submitOfferUrlsJob(CreateSourcingJobRequest(offerUrls = listOf("1057376718563"), provider = "APIFY_1688"))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_PROVIDER_UNAVAILABLE)

        assertThatThrownBy {
            h.jobService.submitOfferUrlsJob(CreateSourcingJobRequest(offerUrls = listOf("invalid"), provider = "MOCK_1688"))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_REQUEST_LIMIT_EXCEEDED)

        h.sourcingProps.apify.maxUrlsPerJob = 1
        assertThatThrownBy {
            h.jobService.submitOfferUrlsJob(
                CreateSourcingJobRequest(offerUrls = listOf("1057376718563", "992694946005"), provider = "MOCK_1688"),
            )
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_REQUEST_LIMIT_EXCEEDED)
    }
}
