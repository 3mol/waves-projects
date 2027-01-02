package cc.miaooo.waves.goods.sourcing.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.sourcing.dto.PriceTierDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingAttributeDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingDraftDetailResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingDraftSummaryResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaAssetDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaStatus
import cc.miaooo.waves.goods.sourcing.dto.SourcingSkuDraftDto
import cc.miaooo.waves.goods.sourcing.dto.SpecMappingDto
import cc.miaooo.waves.goods.sourcing.dto.SupplierSummaryDto
import cc.miaooo.waves.goods.sourcing.dto.UpdateSourcingDraftRequest
import cc.miaooo.waves.goods.sourcing.dto.VariantOptionDto
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraft
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.media.SourcingMediaIngestService
import cc.miaooo.waves.goods.sourcing.repository.SourcingDraftRepository
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class SourcingDraftService(
    private val draftRepository: SourcingDraftRepository,
    private val mediaIngestService: SourcingMediaIngestService,
) {

    private val objectMapper: ObjectMapper = jacksonObjectMapper()

    @Transactional(readOnly = true)
    fun listDrafts(
        draftStatus: SourcingDraftStatus?,
        keyword: String?,
        sourceOfferId: String?,
        jobCode: String?,
        pageable: Pageable,
    ): PageResponse<SourcingDraftSummaryResponse> =
        draftRepository.search(draftStatus, keyword, sourceOfferId, jobCode, pageable)
            .toResponse(::toSummaryResponse)

    @Transactional(readOnly = true)
    fun getDraftDetail(draftCode: String): SourcingDraftDetailResponse =
        toDetailResponse(requireDraft(draftCode))

    fun updateDraft(draftCode: String, request: UpdateSourcingDraftRequest): SourcingDraftDetailResponse {
        val draft = requireDraft(draftCode)
        if (draft.draftStatus != SourcingDraftStatus.DRAFT) {
            throw BusinessException(
                BusinessException.SOURCING_DRAFT_STATUS_INVALID,
                "仅待清洗草稿（DRAFT）允许编辑，当前状态: ${draft.draftStatus}",
            )
        }
        val cleanImages = request.imageUrls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        draft.title = request.title.trim().take(512)
        draft.description = request.description
        draft.brand = request.brand.trim().take(128)
        draft.targetCategoryCode = request.targetCategoryCode.trim().take(64)
        draft.targetSpuCode = request.targetSpuCode.trim().take(128)
        draft.imagesJson = objectMapper.writeValueAsString(cleanImages)
        draft.thumbnailUrl = request.thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() } ?: cleanImages.firstOrNull()
        draft.specMappingsJson = objectMapper.writeValueAsString(request.specMappings)
        draft.skuDraftsJson = objectMapper.writeValueAsString(request.skuDrafts)
        draftRepository.save(draft)
        return toDetailResponse(draft)
    }

    fun ignoreOrRestoreDraft(draftCode: String, restore: Boolean): SourcingDraftDetailResponse {
        val draft = requireDraft(draftCode)
        if (draft.draftStatus == SourcingDraftStatus.IMPORTED) {
            throw BusinessException(
                BusinessException.SOURCING_DRAFT_STATUS_INVALID,
                "已入库草稿（IMPORTED）不允许忽略或重置",
            )
        }
        draft.draftStatus = if (restore) SourcingDraftStatus.DRAFT else SourcingDraftStatus.IGNORED
        draftRepository.save(draft)
        return toDetailResponse(draft)
    }

    /**
     * 一键重试草稿内归档失败的图片，成功后自动回填草稿主图、详情图、SKU 缩略图（不覆盖已 IMPORTED 的草稿正文）。
     */
    fun retryFailedMedia(draftCode: String, uploaderCode: String? = null): SourcingDraftDetailResponse {
        val draft = requireDraft(draftCode)
        val existingAssets = readMediaAssets(draft.mediaAssetsJson)
        val collectionName = draft.mediaCollectionName?.takeIf { it.isNotBlank() }
            ?: SourcingMediaIngestService.buildCollectionName(draft.sourcePlatform, draft.sourceOfferId, draft.title)

        val retried = mediaIngestService.retryFailed(
            platform = draft.sourcePlatform,
            offerId = draft.sourceOfferId,
            collectionName = collectionName,
            existingAssets = existingAssets,
            uploaderCode = uploaderCode,
        )
        draft.mediaCollectionName = retried.collectionName
        draft.mediaAssetsJson = objectMapper.writeValueAsString(retried.assets)

        if (draft.draftStatus != SourcingDraftStatus.IMPORTED && retried.sourceUrlToAccessPath.isNotEmpty()) {
            val urlMap = retried.sourceUrlToAccessPath
            val codeMap = retried.sourceUrlToAssetCode
            val images = readStringList(draft.imagesJson).map { urlMap[it] ?: it }
            val detailImages = readStringList(draft.detailImagesJson).map { urlMap[it] ?: it }
            val thumb = draft.thumbnailUrl?.let { urlMap[it] ?: it } ?: images.firstOrNull()
            val skus = readSkuDrafts(draft.skuDraftsJson).map { sku ->
                val src = sku.sourceImageUrl
                val resolved = src?.let { urlMap[it] }
                if (resolved != null) {
                    sku.copy(imageUrl = resolved, mediaAssetCode = codeMap[src] ?: sku.mediaAssetCode)
                } else {
                    sku
                }
            }
            draft.imagesJson = objectMapper.writeValueAsString(images)
            draft.detailImagesJson = objectMapper.writeValueAsString(detailImages)
            draft.thumbnailUrl = thumb
            draft.skuDraftsJson = objectMapper.writeValueAsString(skus)
        }
        draftRepository.save(draft)
        return toDetailResponse(draft)
    }

    fun requireDraft(draftCode: String): SourcingDraft =
        draftRepository.findByDraftCode(draftCode.trim())
            ?: throw BusinessException(BusinessException.SOURCING_DRAFT_NOT_FOUND, "采集草稿不存在: $draftCode")

    fun toSummaryResponse(draft: SourcingDraft): SourcingDraftSummaryResponse {
        val skus = readSkuDrafts(draft.skuDraftsJson)
        val supplier = readSupplier(draft.supplierJson)
        val mediaAssets = readMediaAssets(draft.mediaAssetsJson)
        return SourcingDraftSummaryResponse(
            id = draft.id,
            draftCode = draft.draftCode,
            latestJobCode = draft.latestJobCode,
            mediaCollectionName = draft.mediaCollectionName,
            mediaFailedCount = mediaAssets.count { it.status == SourcingMediaStatus.FAILED },
            sourcePlatform = draft.sourcePlatform,
            sourceOfferId = draft.sourceOfferId,
            sourceUrl = draft.sourceUrl,
            draftStatus = draft.draftStatus,
            title = draft.title,
            titleTranslated = draft.titleTranslated,
            targetCategoryCode = draft.targetCategoryCode,
            targetSpuCode = draft.targetSpuCode,
            thumbnailUrl = draft.thumbnailUrl,
            currency = draft.currency,
            priceMin = draft.priceMin,
            priceMax = draft.priceMax,
            minOrderQuantity = draft.minOrderQuantity,
            unitWeightKg = draft.unitWeightKg,
            skuCount = skus.size,
            selectedSkuCount = skus.count { it.selected },
            supplierBadge = supplier.badge,
            supplierCompanyName = supplier.companyName,
            importedSpuCode = draft.importedSpuCode,
            updatedAt = draft.updatedAt,
            createdAt = draft.createdAt,
        )
    }

    fun toDetailResponse(draft: SourcingDraft) = SourcingDraftDetailResponse(
        id = draft.id,
        draftCode = draft.draftCode,
        latestJobCode = draft.latestJobCode,
        mediaCollectionName = draft.mediaCollectionName,
        mediaAssets = readMediaAssets(draft.mediaAssetsJson),
        sourcePlatform = draft.sourcePlatform,
        sourceOfferId = draft.sourceOfferId,
        sourceUrl = draft.sourceUrl,
        draftStatus = draft.draftStatus,
        title = draft.title,
        titleTranslated = draft.titleTranslated,
        description = draft.description,
        brand = draft.brand,
        targetCategoryCode = draft.targetCategoryCode,
        targetSpuCode = draft.targetSpuCode,
        thumbnailUrl = draft.thumbnailUrl,
        imageUrls = readStringList(draft.imagesJson),
        detailImageUrls = readStringList(draft.detailImagesJson),
        currency = draft.currency,
        priceType = draft.priceType,
        priceMin = draft.priceMin,
        priceMax = draft.priceMax,
        minOrderQuantity = draft.minOrderQuantity,
        unitWeightKg = draft.unitWeightKg,
        shippingFeeCny = draft.shippingFeeCny,
        dropshippingSupported = draft.dropshippingSupported,
        priceTiers = readPriceTiers(draft.priceTiersJson),
        supplier = readSupplier(draft.supplierJson),
        attributes = readAttributes(draft.attributesJson),
        variantOptions = readVariantOptions(draft.variantOptionsJson),
        specMappings = readSpecMappings(draft.specMappingsJson),
        skuDrafts = readSkuDrafts(draft.skuDraftsJson),
        rawPayloadJson = draft.rawPayloadJson,
        importedSpuCode = draft.importedSpuCode,
        importedSkuCodes = readStringList(draft.importedSkuCodesJson),
        importedAt = draft.importedAt,
        createdAt = draft.createdAt,
        updatedAt = draft.updatedAt,
    )

    internal fun readStringList(json: String): List<String> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<String>>() {}) }.getOrDefault(emptyList())

    internal fun readMediaAssets(json: String): List<SourcingMediaAssetDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<SourcingMediaAssetDto>>() {}) }.getOrDefault(emptyList())

    internal fun readPriceTiers(json: String): List<PriceTierDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<PriceTierDto>>() {}) }.getOrDefault(emptyList())

    internal fun readSupplier(json: String): SupplierSummaryDto =
        runCatching { objectMapper.readValue(json, SupplierSummaryDto::class.java) }.getOrDefault(SupplierSummaryDto())

    internal fun readAttributes(json: String): List<SourcingAttributeDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<SourcingAttributeDto>>() {}) }.getOrDefault(emptyList())

    internal fun readVariantOptions(json: String): List<VariantOptionDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<VariantOptionDto>>() {}) }.getOrDefault(emptyList())

    internal fun readSpecMappings(json: String): List<SpecMappingDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<SpecMappingDto>>() {}) }.getOrDefault(emptyList())

    internal fun readSkuDrafts(json: String): List<SourcingSkuDraftDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<SourcingSkuDraftDto>>() {}) }.getOrDefault(emptyList())
}
