package cc.miaooo.waves.goods.publish.dto

import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.common.event.PublishStepLog
import java.math.BigDecimal
import java.time.LocalDateTime

data class PublishOptionDto(
    val title: String,
    val values: List<String> = emptyList(),
)

data class PublishPriceDto(
    val currencyCode: String,
    val amount: BigDecimal,
)

data class PublishChannelConfigDto(
    val salesChannelIds: List<String> = emptyList(),
    val shippingProfileId: String? = null,
    val categoryIds: List<String> = emptyList(),
    val discountable: Boolean = true,
    val weight: BigDecimal? = null,
    val length: BigDecimal? = null,
    val width: BigDecimal? = null,
    val height: BigDecimal? = null,
    val originCountry: String? = null,
    val hsCode: String? = null,
    val material: String? = null,
)

data class PublishVariantDto(
    val skuCode: String,
    val platformSku: String,
    val variantTitle: String,
    val selected: Boolean = true,
    val options: Map<String, String> = emptyMap(),
    val prices: List<PublishPriceDto> = emptyList(),
    val allowBackorder: Boolean = false,
    val barcode: String? = null,
    val externalVariantId: String? = null,
)

data class SaveSpuListingRequest(
    val title: String,
    val subtitle: String? = null,
    val handle: String,
    val description: String = "",
    val targetStatus: String = "published",
    val thumbnailUrl: String? = null,
    val imageUrls: List<String> = emptyList(),
    val options: List<PublishOptionDto> = emptyList(),
    val channelConfig: PublishChannelConfigDto = PublishChannelConfigDto(),
    val variants: List<PublishVariantDto> = emptyList(),
)

/**
 * 可选的远端渠道元数据快照（由前端从 `/api/sync/publish-metadata` 获取后传入预校验，保持 `waves-goods` 与渠道中枢零 Feign 耦合）。
 */
data class PrecheckChannelSnapshot(
    val reachable: Boolean = true,
    val adapterEnabled: Boolean = true,
    val enabledSalesChannelIds: List<String> = emptyList(),
    val validShippingProfileIds: List<String> = emptyList(),
    val regionCurrencyCodes: List<String> = listOf("EUR", "USD"),
    val sellableStockBySku: Map<String, Int> = emptyMap(),
)

data class PrecheckSpuListingRequest(
    val channelSnapshot: PrecheckChannelSnapshot? = null,
)

enum class PublishIssueSeverity {
    ERROR,
    WARNING,
}

enum class PublishIssueScope {
    SPU,
    CHANNEL_CONFIG,
    VARIANT,
    IMAGES,
}

/**
 * 校验问题项（纯业务语义字段 `fieldPath` / `targetCode`，不含任何前端 DOM ID）。
 */
data class PublishValidationIssue(
    val code: String,
    val severity: PublishIssueSeverity,
    val scope: PublishIssueScope,
    val fieldPath: String,
    val targetCode: String? = null,
    val title: String,
    val message: String,
)

data class PublishPrecheckResponse(
    val publishable: Boolean,
    val blockingCount: Int,
    val warningCount: Int,
    val channelReachable: Boolean,
    val issues: List<PublishValidationIssue>,
)

data class SpuChannelListingResponse(
    val id: Long?,
    val spuCode: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val publishStatus: SpuPublishStatus,
    val targetStatus: String,
    val title: String,
    val subtitle: String?,
    val handle: String,
    val description: String,
    val thumbnailUrl: String?,
    val imageUrls: List<String>,
    val options: List<PublishOptionDto>,
    val channelConfig: PublishChannelConfigDto,
    val variants: List<PublishVariantDto>,
    val externalProductId: String?,
    val lastPublishRequestId: String?,
    val lastErrorCode: String?,
    val lastErrorMessage: String?,
    val lastPublishedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)

data class SpuPublishLogResponse(
    val id: Long?,
    val listingId: Long,
    val publishRequestId: String,
    val action: PublishAction,
    val status: String,
    val errorCode: String?,
    val errorSummary: String?,
    val stepLogs: List<PublishStepLog>,
    val operatorName: String?,
    val startedAt: LocalDateTime,
    val finishedAt: LocalDateTime?,
)
