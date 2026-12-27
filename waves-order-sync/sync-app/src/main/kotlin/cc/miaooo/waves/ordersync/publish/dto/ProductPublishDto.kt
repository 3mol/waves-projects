package cc.miaooo.waves.ordersync.publish.dto

import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.ordersync.publish.ProductPublishRecordStatus
import cc.miaooo.waves.ordersync.spi.ChannelCategoryOption
import cc.miaooo.waves.ordersync.spi.ChannelRegionOption
import cc.miaooo.waves.ordersync.spi.ChannelSalesChannelOption
import cc.miaooo.waves.ordersync.spi.ChannelShippingProfileOption
import cc.miaooo.waves.ordersync.spi.ChannelStockLocationOption
import java.time.Instant
import java.time.LocalDateTime

data class PublishMetadataResponse(
    val shopCode: String,
    val salesPlatform: SalesPlatform?,
    val adapterName: String,
    val adapterEnabled: Boolean,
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

data class ProductPublishRecordResponse(
    val id: Long?,
    val publishRequestId: String,
    val listingId: Long,
    val spuCode: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val action: PublishAction,
    val status: ProductPublishRecordStatus,
    val adapterName: String,
    val externalProductId: String?,
    val errorCode: String?,
    val lastError: String?,
    val stepLogs: List<PublishStepLog>,
    val retryCount: Int,
    val lastAttemptedAt: LocalDateTime?,
    val createdAt: LocalDateTime?,
    val updatedAt: LocalDateTime?,
)
