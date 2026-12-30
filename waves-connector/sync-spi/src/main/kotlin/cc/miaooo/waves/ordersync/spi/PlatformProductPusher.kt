package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.PublishChannelConfigPayload
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantPayload
import java.time.Instant

data class ChannelSalesChannelOption(
    val id: String,
    val name: String,
    val disabled: Boolean = false,
)

data class ChannelShippingProfileOption(
    val id: String,
    val name: String,
    val type: String? = null,
)

data class ChannelRegionOption(
    val id: String,
    val name: String,
    val currencyCode: String,
    val countries: List<String> = emptyList(),
)

data class ChannelStockLocationOption(
    val id: String,
    val name: String,
)

data class ChannelCategoryOption(
    val id: String,
    val name: String,
    val handle: String? = null,
    val active: Boolean = true,
    val parentCategoryId: String? = null,
)

data class ChannelPublishMetadata(
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val adapterName: String,
    val reachable: Boolean,
    val errorMessage: String? = null,
    val salesChannels: List<ChannelSalesChannelOption> = emptyList(),
    val shippingProfiles: List<ChannelShippingProfileOption> = emptyList(),
    val regions: List<ChannelRegionOption> = emptyList(),
    val supportedCurrencies: List<String> = emptyList(),
    val stockLocations: List<ChannelStockLocationOption> = emptyList(),
    val categories: List<ChannelCategoryOption> = emptyList(),
    val fetchedAt: Instant = Instant.now(),
)

data class PushProductCommand(
    val publishRequestId: String,
    val listingId: Long,
    val spuCode: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val targetStatus: String,
    val existingExternalProductId: String? = null,
    val title: String,
    val subtitle: String? = null,
    val handle: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val imageUrls: List<String> = emptyList(),
    val options: List<PublishOptionPayload> = emptyList(),
    val channelConfig: PublishChannelConfigPayload = PublishChannelConfigPayload(),
    val variants: List<PublishVariantPayload> = emptyList(),
)

data class UnpublishProductCommand(
    val publishRequestId: String,
    val listingId: Long,
    val spuCode: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val externalProductId: String? = null,
    val handle: String,
)

data class PublishedVariantMapping(
    val skuCode: String,
    val platformSku: String,
    val externalVariantId: String,
    val variantTitle: String = "",
    val inventoryMetaJson: String = "{}",
)

data class ProductPushReceipt(
    val adapterName: String,
    val externalProductId: String,
    val externalStatus: String,
    val externalUpdatedAt: Instant? = null,
    val variantMappings: List<PublishedVariantMapping> = emptyList(),
    val rawProductJson: String? = null,
    val stepLogs: List<PublishStepLog> = emptyList(),
)

/**
 * 商品刊登/下架失败异常：携带错误码、中文根因摘要、是否可重试以及结构化步骤日志。
 */
class PlatformProductPushException(
    adapterName: String,
    val errorCode: String,
    val errorSummary: String,
    val retryable: Boolean,
    val stepLogs: List<PublishStepLog> = emptyList(),
    cause: Throwable? = null,
) : PlatformIntegrationException(adapterName, errorSummary, cause)

/**
 * 核心能力 SPI 6：向外部平台探测刊登元数据、幂等创建/增量更新 SPU 商品以及下架商品。
 */
interface PlatformProductPusher : PlatformAdapterPort {
    fun fetchPublishMetadata(shopCode: String, forceRefresh: Boolean = false): ChannelPublishMetadata
    fun pushProduct(command: PushProductCommand): ProductPushReceipt
    fun unpublishProduct(command: UnpublishProductCommand): ProductPushReceipt
}
