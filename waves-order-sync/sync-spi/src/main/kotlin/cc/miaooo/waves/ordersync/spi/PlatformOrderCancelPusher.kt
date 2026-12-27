package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform

data class PushOrderCancelCommand(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val reason: String? = null,
)

data class OrderCancelPushReceipt(
    val adapterName: String,
    val externalOrderId: String,
    val alreadyCancelled: Boolean = false,
    val message: String,
)

/**
 * 核心能力 SPI 5：同步取消订单至外部平台。
 */
interface PlatformOrderCancelPusher : PlatformAdapterPort {
    fun pushOrderCancel(command: PushOrderCancelCommand): OrderCancelPushReceipt
}
