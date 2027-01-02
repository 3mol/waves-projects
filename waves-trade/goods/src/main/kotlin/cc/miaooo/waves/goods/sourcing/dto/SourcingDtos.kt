package cc.miaooo.waves.goods.sourcing.dto

import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingTriggerMode
import cc.miaooo.waves.goods.sourcing.entity.SpecMappingMode
import jakarta.validation.constraints.NotEmpty
import java.math.BigDecimal
import java.time.LocalDateTime

enum class SourcingMediaRole {
    MAIN,
    SKU,
    DETAIL,
}

enum class SourcingMediaStatus {
    READY,
    FAILED,
}

data class SourcingMediaAssetDto(
    val sourceUrl: String = "",
    val sourceUrlHash: String = "",
    val role: SourcingMediaRole = SourcingMediaRole.MAIN,
    val sortOrder: Int = 0,
    val uploaderProvider: String = "BASE_ASSET",
    val assetCode: String? = null,
    val accessPath: String? = null,
    val contentType: String? = null,
    val sizeBytes: Long? = null,
    val status: SourcingMediaStatus = SourcingMediaStatus.READY,
    val errorMessage: String? = null,
)

data class SourcingMediaUploaderInfoDto(
    val providerCode: String,
    val available: Boolean,
    val unavailableReason: String?,
)

data class PriceTierDto(
    val minQuantity: Int = 1,
    val maxQuantity: Int? = null,
    val price: BigDecimal = BigDecimal.ZERO,
)

data class SourcingAttributeDto(
    val name: String = "",
    val value: String = "",
    val nameTranslated: String? = null,
    val valueTranslated: String? = null,
)

data class VariantOptionDto(
    val name: String = "",
    val values: List<String> = emptyList(),
    val nameTranslated: String? = null,
    val valuesTranslated: List<String> = emptyList(),
)

data class SpecMappingDto(
    val sourceAxisName: String = "",
    val sourceAxisNameTranslated: String? = null,
    val mode: SpecMappingMode = SpecMappingMode.AUTO_CREATE,
    val targetAttributeCode: String? = null,
    val newAttributeName: String? = null,
)

data class SourcingSkuDraftDto(
    val sourceSkuId: String? = null,
    val skuCode: String = "",
    val name: String = "",
    val type: String = "SINGLE",
    val specs: Map<String, String> = emptyMap(),
    val costPriceCny: BigDecimal = BigDecimal.ZERO,
    val salePrice: BigDecimal = BigDecimal.ZERO,
    val sourceStock: Int? = null,
    val selected: Boolean = true,
    val imageUrl: String? = null,
    val sourceImageUrl: String? = null,
    val mediaAssetCode: String? = null,
)

data class SupplierSummaryDto(
    val companyName: String? = null,
    val companyNameTranslated: String? = null,
    val memberId: String? = null,
    val shopUrl: String? = null,
    val businessType: String? = null,
    val isFactory: Boolean? = null,
    val badge: String? = null,
    val trustPassYears: Int? = null,
    val isTrustPassMember: Boolean? = null,
    val province: String? = null,
    val city: String? = null,
    val shipsFrom: String? = null,
    val repurchaseRatePercent: BigDecimal? = null,
    val scores: Map<String, BigDecimal> = emptyMap(),
)

data class CreateSourcingJobRequest(
    @field:NotEmpty(message = "至少需要提供一个 1688 商品链接或 offerId")
    val offerUrls: List<String>,
    val provider: String = "APIFY_1688",
    val mediaUploader: String? = null,
    val translateTo: String? = null,
    val includeDetailImages: Boolean = false,
)

data class SourcingProviderInfoDto(
    val providerCode: String,
    val available: Boolean,
    val unavailableReason: String?,
)

data class SourcingProvidersResponse(
    val providers: List<SourcingProviderInfoDto>,
    val mediaUploaders: List<SourcingMediaUploaderInfoDto>,
    val maxUrlsPerJob: Int,
    val maxChargeUsd: BigDecimal,
    val defaultMediaUploader: String,
)

data class SourcingJobItemResultDto(
    val offerId: String? = null,
    val status: String = "",
    val draftCode: String? = null,
    val mediaCollectionName: String? = null,
    val imagesReadyCount: Int = 0,
    val imagesFailedCount: Int = 0,
    val errorCode: String? = null,
    val errorMessage: String? = null,
)

data class SourcingJobResultSummaryDto(
    val invalidInputs: List<String> = emptyList(),
    val items: List<SourcingJobItemResultDto> = emptyList(),
)

data class SourcingJobResponse(
    val id: Long?,
    val jobCode: String,
    val sourcePlatform: String,
    val provider: String,
    val triggerMode: SourcingTriggerMode,
    val status: SourcingJobStatus,
    val externalRunId: String?,
    val externalDatasetId: String?,
    val totalRequested: Int,
    val succeededCount: Int,
    val failedCount: Int,
    val estimatedCostUsd: BigDecimal,
    val errorMessage: String?,
    val operatorName: String?,
    val resultSummary: SourcingJobResultSummaryDto,
    val startedAt: LocalDateTime?,
    val finishedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)

data class SourcingDraftSummaryResponse(
    val id: Long?,
    val draftCode: String,
    val latestJobCode: String?,
    val mediaCollectionName: String?,
    val mediaFailedCount: Int,
    val sourcePlatform: String,
    val sourceOfferId: String,
    val sourceUrl: String,
    val draftStatus: SourcingDraftStatus,
    val title: String,
    val titleTranslated: String?,
    val targetCategoryCode: String,
    val targetSpuCode: String,
    val thumbnailUrl: String?,
    val currency: String,
    val priceMin: BigDecimal?,
    val priceMax: BigDecimal?,
    val minOrderQuantity: Int?,
    val unitWeightKg: BigDecimal?,
    val skuCount: Int,
    val selectedSkuCount: Int,
    val supplierBadge: String?,
    val supplierCompanyName: String?,
    val importedSpuCode: String?,
    val updatedAt: LocalDateTime,
    val createdAt: LocalDateTime = updatedAt,
)

data class SourcingDraftDetailResponse(
    val id: Long?,
    val draftCode: String,
    val latestJobCode: String?,
    val mediaCollectionName: String?,
    val mediaAssets: List<SourcingMediaAssetDto>,
    val sourcePlatform: String,
    val sourceOfferId: String,
    val sourceUrl: String,
    val draftStatus: SourcingDraftStatus,
    val title: String,
    val titleTranslated: String?,
    val description: String,
    val brand: String,
    val targetCategoryCode: String,
    val targetSpuCode: String,
    val thumbnailUrl: String?,
    val imageUrls: List<String>,
    val detailImageUrls: List<String>,
    val currency: String,
    val priceType: String?,
    val priceMin: BigDecimal?,
    val priceMax: BigDecimal?,
    val minOrderQuantity: Int?,
    val unitWeightKg: BigDecimal?,
    val shippingFeeCny: BigDecimal?,
    val dropshippingSupported: Boolean?,
    val priceTiers: List<PriceTierDto>,
    val supplier: SupplierSummaryDto,
    val attributes: List<SourcingAttributeDto>,
    val variantOptions: List<VariantOptionDto>,
    val specMappings: List<SpecMappingDto>,
    val skuDrafts: List<SourcingSkuDraftDto>,
    val rawPayloadJson: String,
    val importedSpuCode: String?,
    val importedSkuCodes: List<String>,
    val importedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)

data class UpdateSourcingDraftRequest(
    val title: String,
    val description: String = "",
    val brand: String = "",
    val targetCategoryCode: String = "",
    val targetSpuCode: String = "",
    val thumbnailUrl: String? = null,
    val imageUrls: List<String> = emptyList(),
    val specMappings: List<SpecMappingDto> = emptyList(),
    val skuDrafts: List<SourcingSkuDraftDto> = emptyList(),
)

data class SourcingImportResponse(
    val draftCode: String,
    val spuCode: String,
    val skuCodes: List<String>,
    val createdAttributeCodes: List<String>,
    val imageCount: Int,
    val importedAt: LocalDateTime,
)
