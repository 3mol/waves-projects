package cc.miaooo.waves.goods.sourcing.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.sourcing.config.SourcingProperties
import cc.miaooo.waves.goods.sourcing.dto.CreateSourcingJobRequest
import cc.miaooo.waves.goods.sourcing.dto.SourcingJobItemResultDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingJobResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingJobResultSummaryDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaAssetDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaRole
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaUploaderInfoDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingProviderInfoDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingProvidersResponse
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraft
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJob
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingTriggerMode
import cc.miaooo.waves.goods.sourcing.media.BaseAssetMediaUploader
import cc.miaooo.waves.goods.sourcing.media.LocalMockMediaUploader
import cc.miaooo.waves.goods.sourcing.media.SourcingImageCandidate
import cc.miaooo.waves.goods.sourcing.media.SourcingMediaIngestService
import cc.miaooo.waves.goods.sourcing.provider.Mock1688SourcingProvider
import cc.miaooo.waves.goods.sourcing.provider.SourcingProvider
import cc.miaooo.waves.goods.sourcing.repository.SourcingDraftRepository
import cc.miaooo.waves.goods.sourcing.repository.SourcingJobRepository
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

@Service
class SourcingJobService(
    private val jobRepository: SourcingJobRepository,
    private val draftRepository: SourcingDraftRepository,
    private val providers: List<SourcingProvider>,
    private val mediaIngestService: SourcingMediaIngestService,
    private val sourcingProperties: SourcingProperties,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val objectMapper: ObjectMapper = jacksonObjectMapper()

    fun listProviders(): SourcingProvidersResponse = SourcingProvidersResponse(
        providers = providers.map {
            SourcingProviderInfoDto(
                providerCode = it.providerCode,
                available = it.isAvailable(),
                unavailableReason = it.unavailableReason(),
            )
        },
        mediaUploaders = mediaIngestService.listUploaders().map {
            SourcingMediaUploaderInfoDto(
                providerCode = it.providerCode,
                available = it.isAvailable(),
                unavailableReason = it.unavailableReason(),
            )
        },
        maxUrlsPerJob = sourcingProperties.apify.maxUrlsPerJob,
        maxChargeUsd = sourcingProperties.apify.maxChargeUsd,
        defaultMediaUploader = sourcingProperties.media.defaultUploader,
    )

    fun submitOfferUrlsJob(request: CreateSourcingJobRequest, operatorName: String? = null): SourcingJobResponse {
        val providerCode = request.provider.trim().uppercase()
        val provider = resolveProvider(providerCode)
        val unavailable = provider.unavailableReason()
        if (unavailable != null) {
            throw BusinessException(BusinessException.SOURCING_PROVIDER_UNAVAILABLE, unavailable)
        }

        val parsed = OfferUrlParser.parse(request.offerUrls)
        if (parsed.entries.isEmpty()) {
            throw BusinessException(BusinessException.SOURCING_REQUEST_LIMIT_EXCEEDED, "未解析到合法的 1688 商品链接或 offerId")
        }
        val maxUrls = sourcingProperties.apify.maxUrlsPerJob.coerceAtLeast(1)
        if (parsed.entries.size > maxUrls) {
            throw BusinessException(
                BusinessException.SOURCING_REQUEST_LIMIT_EXCEEDED,
                "单次最多采集 $maxUrls 条 1688 商品（当前 ${parsed.entries.size} 条）",
            )
        }

        // Mock 采集默认走 LOCAL_MOCK，真实 Apify 默认走 waves-base 素材中心（RustFS/S3）
        val effectiveUploader = request.mediaUploader?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: if (providerCode == Mock1688SourcingProvider.CODE) {
                LocalMockMediaUploader.CODE
            } else {
                sourcingProperties.media.defaultUploader.trim().uppercase().ifEmpty { BaseAssetMediaUploader.CODE }
            }
        mediaIngestService.requireAvailableUploader(effectiveUploader)

        val now = LocalDateTime.now()
        val jobCode = buildJobCode(now)
        val canonicalUrls = parsed.entries.map { it.canonicalUrl }
        val maxChargeUsd = sourcingProperties.apify.maxChargeUsd
        val requestMeta = mapOf(
            "offerUrls" to canonicalUrls,
            "invalidInputs" to parsed.invalidInputs,
            "translateTo" to request.translateTo?.trim().orEmpty(),
            "includeDetailImages" to request.includeDetailImages,
            "mediaUploader" to effectiveUploader,
        )

        val submitted = provider.submitOfferUrlsJob(canonicalUrls, request.translateTo, maxChargeUsd)
        val job = SourcingJob().apply {
            this.jobCode = jobCode
            this.sourcePlatform = SOURCE_PLATFORM_1688
            this.provider = providerCode
            this.triggerMode = SourcingTriggerMode.OFFER_URLS
            this.status = SourcingJobStatus.RUNNING
            this.externalRunId = submitted.externalRunId
            this.externalDatasetId = submitted.externalDatasetId
            this.requestPayloadJson = objectMapper.writeValueAsString(requestMeta)
            this.resultSummaryJson = objectMapper.writeValueAsString(
                SourcingJobResultSummaryDto(invalidInputs = parsed.invalidInputs),
            )
            this.totalRequested = parsed.entries.size
            this.estimatedCostUsd = if (providerCode == Mock1688SourcingProvider.CODE) {
                BigDecimal.ZERO
            } else {
                BigDecimal("0.002").multiply(BigDecimal(parsed.entries.size))
            }
            this.operatorName = operatorName
            this.startedAt = now
        }
        jobRepository.save(job)

        if (submitted.immediateTerminal) {
            completeFromDataset(
                job = job,
                provider = provider,
                datasetId = submitted.externalDatasetId,
                usageUsd = BigDecimal.ZERO,
            )
        }
        return toJobResponse(job)
    }

    fun getJob(jobCode: String): SourcingJobResponse = toJobResponse(requireJob(jobCode))

    fun listJobs(
        status: SourcingJobStatus?,
        provider: String?,
        pageable: Pageable,
    ): PageResponse<SourcingJobResponse> =
        jobRepository.search(status, provider, pageable).toResponse(::toJobResponse)

    fun syncJob(jobCode: String): SourcingJobResponse {
        val job = requireJob(jobCode)
        if (job.status != SourcingJobStatus.RUNNING && job.status != SourcingJobStatus.PENDING) {
            return toJobResponse(job)
        }
        processRunningJob(job)
        return toJobResponse(job)
    }

    fun pollRunningJobs(): Int {
        val running = jobRepository.listByStatus(SourcingJobStatus.RUNNING)
        var processed = 0
        for (job in running) {
            try {
                processRunningJob(job)
                processed++
            } catch (ex: Exception) {
                log.warn("轮询采集任务失败: jobCode={}, error={}", job.jobCode, ex.message)
            }
        }
        return processed
    }

    private fun processRunningJob(job: SourcingJob) {
        val timeoutMinutes = sourcingProperties.jobTimeoutMinutes.coerceAtLeast(1L)
        val started = job.startedAt ?: job.createdAt
        if (started.plusMinutes(timeoutMinutes).isBefore(LocalDateTime.now())) {
            job.status = SourcingJobStatus.FAILED
            job.errorMessage = "采集任务超时（超过 ${timeoutMinutes} 分钟）"
            job.finishedAt = LocalDateTime.now()
            jobRepository.save(job)
            return
        }

        val runId = job.externalRunId
        if (runId.isNullOrBlank()) {
            job.status = SourcingJobStatus.FAILED
            job.errorMessage = "缺少 externalRunId"
            job.finishedAt = LocalDateTime.now()
            jobRepository.save(job)
            return
        }

        val provider = resolveProvider(job.provider)
        val statusResult = provider.pollJobStatus(runId)
        if (!statusResult.externalDatasetId.isNullOrBlank()) {
            job.externalDatasetId = statusResult.externalDatasetId
        }
        if (!statusResult.isTerminal) {
            jobRepository.save(job)
            return
        }
        if (!statusResult.isSucceeded) {
            job.status = SourcingJobStatus.FAILED
            job.errorMessage = statusResult.errorMessage ?: "上游运行失败: ${statusResult.status}"
            job.finishedAt = LocalDateTime.now()
            if (statusResult.usageTotalUsd != null) {
                job.estimatedCostUsd = statusResult.usageTotalUsd
            }
            jobRepository.save(job)
            return
        }
        val datasetId = job.externalDatasetId
        if (datasetId.isNullOrBlank()) {
            job.status = SourcingJobStatus.FAILED
            job.errorMessage = "任务已完成但未返回 datasetId"
            job.finishedAt = LocalDateTime.now()
            jobRepository.save(job)
            return
        }
        completeFromDataset(job, provider, datasetId, statusResult.usageTotalUsd)
    }

    private fun completeFromDataset(
        job: SourcingJob,
        provider: SourcingProvider,
        datasetId: String,
        usageUsd: BigDecimal?,
    ) {
        val reqNode = runCatching { objectMapper.readTree(job.requestPayloadJson) }.getOrNull()
        val includeDetailImages = reqNode?.path("includeDetailImages")?.asBoolean(false) ?: false
        val mediaUploader = reqNode?.path("mediaUploader")?.asText("")?.takeIf { it.isNotBlank() }
        val invalidInputs = reqNode?.path("invalidInputs")
            ?.takeIf { it.isArray }
            ?.mapNotNull { it.asText("").takeIf(String::isNotBlank) }
            ?: emptyList()

        val rawItems = provider.fetchDatasetItems(datasetId)
        val itemResults = mutableListOf<SourcingJobItemResultDto>()
        var succeeded = 0
        var failed = 0
        var hasImageFailures = false

        for (rawNode in rawItems) {
            when (val normalized = Apify1688Normalizer.normalize(rawNode)) {
                is Normalized1688Row.ErrorRow -> {
                    failed++
                    itemResults.add(
                        SourcingJobItemResultDto(
                            offerId = normalized.offerId,
                            status = "ERROR",
                            errorCode = normalized.errorCode,
                            errorMessage = normalized.errorMessage,
                        ),
                    )
                }
                is Normalized1688Row.ProductRow -> {
                    val result = persistProductRow(job, normalized, includeDetailImages, mediaUploader)
                    succeeded++
                    if (result.imagesFailedCount > 0) hasImageFailures = true
                    itemResults.add(result)
                }
            }
        }

        job.succeededCount = succeeded
        job.failedCount = failed
        if (usageUsd != null) {
            job.estimatedCostUsd = usageUsd
        }
        job.status = when {
            succeeded == 0 && failed > 0 -> SourcingJobStatus.FAILED
            succeeded > 0 && (failed > 0 || hasImageFailures) -> SourcingJobStatus.PARTIAL_FAILED
            else -> SourcingJobStatus.SUCCEEDED
        }
        job.resultSummaryJson = objectMapper.writeValueAsString(
            SourcingJobResultSummaryDto(invalidInputs = invalidInputs, items = itemResults),
        )
        job.finishedAt = LocalDateTime.now()
        jobRepository.save(job)
    }

    private fun persistProductRow(
        job: SourcingJob,
        row: Normalized1688Row.ProductRow,
        includeDetailImages: Boolean,
        mediaUploader: String?,
    ): SourcingJobItemResultDto {
        val existing = draftRepository.findBySourcePlatformAndSourceOfferId(SOURCE_PLATFORM_1688, row.offerId)
        val existingAssets = existing?.mediaAssetsJson?.let { json ->
            runCatching {
                objectMapper.readValue(json, object : TypeReference<List<SourcingMediaAssetDto>>() {})
            }.getOrDefault(emptyList())
        } ?: emptyList()

        val candidates = mutableListOf<SourcingImageCandidate>()
        row.mainImageUrls.forEachIndexed { idx, url ->
            candidates.add(SourcingImageCandidate(sourceUrl = url, role = SourcingMediaRole.MAIN, sortOrder = idx))
        }
        row.skuDrafts.forEachIndexed { idx, sku ->
            val src = sku.sourceImageUrl
            if (!src.isNullOrBlank()) {
                candidates.add(SourcingImageCandidate(sourceUrl = src, role = SourcingMediaRole.SKU, sortOrder = idx))
            }
        }
        if (includeDetailImages) {
            row.detailImageUrls.forEachIndexed { idx, url ->
                candidates.add(SourcingImageCandidate(sourceUrl = url, role = SourcingMediaRole.DETAIL, sortOrder = idx))
            }
        }

        val ingestResult = mediaIngestService.ingestForOffer(
            platform = SOURCE_PLATFORM_1688,
            offerId = row.offerId,
            title = row.title,
            candidates = candidates,
            existingAssets = existingAssets,
            uploaderCode = mediaUploader,
        )
        val urlMap = ingestResult.sourceUrlToAccessPath
        val codeMap = ingestResult.sourceUrlToAssetCode

        val resolvedMainImages = row.mainImageUrls.map { urlMap[it] ?: it }
        val resolvedDetailImages = if (includeDetailImages) {
            row.detailImageUrls.map { urlMap[it] ?: it }
        } else {
            row.detailImageUrls
        }
        val resolvedSkus = row.skuDrafts.map { sku ->
            val src = sku.sourceImageUrl
            if (!src.isNullOrBlank()) {
                sku.copy(
                    imageUrl = urlMap[src] ?: src,
                    mediaAssetCode = codeMap[src],
                )
            } else {
                sku
            }
        }

        val draft = if (existing == null) {
            SourcingDraft().apply {
                draftCode = "DRF-1688-${row.offerId}"
                sourcePlatform = SOURCE_PLATFORM_1688
                sourceOfferId = row.offerId
                draftStatus = SourcingDraftStatus.DRAFT
                targetSpuCode = "SPU-1688-${row.offerId}"
                latestJobCode = job.jobCode
                mediaCollectionName = ingestResult.collectionName
                mediaAssetsJson = objectMapper.writeValueAsString(ingestResult.assets)
                applyEditableSnapshot(this, row, resolvedMainImages, resolvedDetailImages, resolvedSkus)
                applyReferenceFields(this, row)
            }
        } else if (existing.draftStatus == SourcingDraftStatus.IMPORTED) {
            // 已入库草稿严格保护：仅刷新行情参考字段与原始报文，不覆盖已确认的编辑内容
            existing.apply {
                latestJobCode = job.jobCode
                mediaCollectionName = existing.mediaCollectionName ?: ingestResult.collectionName
                mediaAssetsJson = objectMapper.writeValueAsString(ingestResult.assets)
                applyReferenceFields(this, row)
            }
        } else {
            existing.apply {
                latestJobCode = job.jobCode
                mediaCollectionName = ingestResult.collectionName
                mediaAssetsJson = objectMapper.writeValueAsString(ingestResult.assets)
                draftStatus = SourcingDraftStatus.DRAFT
                applyEditableSnapshot(this, row, resolvedMainImages, resolvedDetailImages, resolvedSkus)
                applyReferenceFields(this, row)
            }
        }
        draftRepository.save(draft)

        return SourcingJobItemResultDto(
            offerId = row.offerId,
            status = "SUCCEEDED",
            draftCode = draft.draftCode,
            mediaCollectionName = ingestResult.collectionName,
            imagesReadyCount = ingestResult.readyCount,
            imagesFailedCount = ingestResult.failedCount,
        )
    }

    private fun applyEditableSnapshot(
        draft: SourcingDraft,
        row: Normalized1688Row.ProductRow,
        mainImages: List<String>,
        detailImages: List<String>,
        skus: List<cc.miaooo.waves.goods.sourcing.dto.SourcingSkuDraftDto>,
    ) {
        draft.title = row.title.take(512)
        draft.titleTranslated = row.titleTranslated?.take(512)
        draft.description = row.description
        if (draft.brand.isBlank()) {
            draft.brand = row.brand.take(128)
        }
        draft.thumbnailUrl = mainImages.firstOrNull()
        draft.imagesJson = objectMapper.writeValueAsString(mainImages)
        draft.detailImagesJson = objectMapper.writeValueAsString(detailImages)
        draft.specMappingsJson = objectMapper.writeValueAsString(row.specMappings)
        draft.skuDraftsJson = objectMapper.writeValueAsString(skus)
    }

    private fun applyReferenceFields(draft: SourcingDraft, row: Normalized1688Row.ProductRow) {
        draft.sourceUrl = row.sourceUrl
        draft.currency = row.currency
        draft.priceType = row.priceType
        draft.priceMin = row.priceMin
        draft.priceMax = row.priceMax
        draft.minOrderQuantity = row.minOrderQuantity
        draft.unitWeightKg = row.unitWeightKg
        draft.shippingFeeCny = row.shippingFeeCny
        draft.dropshippingSupported = row.dropshippingSupported
        draft.priceTiersJson = objectMapper.writeValueAsString(row.priceTiers)
        draft.supplierJson = objectMapper.writeValueAsString(row.supplier)
        draft.attributesJson = objectMapper.writeValueAsString(row.attributes)
        draft.variantOptionsJson = objectMapper.writeValueAsString(row.variantOptions)
        draft.rawPayloadJson = row.rawPayloadJson
    }

    private fun resolveProvider(providerCode: String): SourcingProvider =
        providers.firstOrNull { it.providerCode.equals(providerCode, ignoreCase = true) }
            ?: throw BusinessException(BusinessException.SOURCING_PROVIDER_UNAVAILABLE, "不支持的采集通道: $providerCode")

    private fun requireJob(jobCode: String): SourcingJob =
        jobRepository.findByJobCode(jobCode.trim())
            ?: throw BusinessException(BusinessException.SOURCING_JOB_NOT_FOUND, "采集任务不存在: $jobCode")

    private fun toJobResponse(job: SourcingJob): SourcingJobResponse {
        val summary = runCatching {
            objectMapper.readValue(job.resultSummaryJson, SourcingJobResultSummaryDto::class.java)
        }.getOrDefault(SourcingJobResultSummaryDto())
        return SourcingJobResponse(
            id = job.id,
            jobCode = job.jobCode,
            sourcePlatform = job.sourcePlatform,
            provider = job.provider,
            triggerMode = job.triggerMode,
            status = job.status,
            externalRunId = job.externalRunId,
            externalDatasetId = job.externalDatasetId,
            totalRequested = job.totalRequested,
            succeededCount = job.succeededCount,
            failedCount = job.failedCount,
            estimatedCostUsd = job.estimatedCostUsd,
            errorMessage = job.errorMessage,
            operatorName = job.operatorName,
            resultSummary = summary,
            startedAt = job.startedAt,
            finishedAt = job.finishedAt,
            createdAt = job.createdAt,
            updatedAt = job.updatedAt,
        )
    }

    private fun buildJobCode(now: LocalDateTime): String {
        val date = now.format(DateTimeFormatter.BASIC_ISO_DATE)
        val suffix = UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
        return "SRC-$date-$suffix"
    }

    companion object {
        const val SOURCE_PLATFORM_1688 = "1688"
    }
}
