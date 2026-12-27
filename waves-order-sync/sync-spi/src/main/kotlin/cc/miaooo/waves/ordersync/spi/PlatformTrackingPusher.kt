package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform

data class TrackedItem(
    val platformSku: String,
    val quantity: Int,
)

data class PushTrackingCommand(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val fulfillmentOrderCode: String,
    val packageCode: String,
    val shipmentCode: String,
    val channelCode: String,
    val trackingNo: String,
    val trackingUrl: String? = null,
    val existingExternalFulfillmentId: String? = null,
    val items: List<TrackedItem>,
)

enum class TrackingWriteStage {
    FULFILLMENT_CREATED,
    SHIPPED,
}

data class TrackingPushReceipt(
    val adapterName: String,
    val externalFulfillmentId: String,
    val externalShipmentId: String? = null,
    val stage: TrackingWriteStage,
    val message: String,
)

/**
 * 核心能力 SPI 3：上报订单物流跟踪号至外部平台。
 */
interface PlatformTrackingPusher : PlatformAdapterPort {
    fun pushTracking(command: PushTrackingCommand): TrackingPushReceipt
}
