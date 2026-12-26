package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform

data class PushInventoryCommand(
    val reportRequestId: String,
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableQty: Int,
    val reportVersion: Long,
    val forceReport: Boolean,
    val externalInventoryMetaJson: String? = null,
)

data class InventoryPushReceipt(
    val adapterName: String,
    val externalRequestId: String,
    val message: String,
    val refreshedInventoryMetaJson: String? = null,
)

/**
 * 核心能力 SPI 4：上报可售库存至外部平台（热路径直读本地 JSONB 元数据，冷路径 404 回源自愈）。
 */
interface PlatformInventoryPusher : PlatformAdapterPort {
    fun pushInventory(command: PushInventoryCommand): InventoryPushReceipt
}
