package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.SalesPlatform

data class InventoryReportCommand(
    val reportRequestId: String,
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableQty: Int,
    val reportVersion: Long,
    val forceReport: Boolean,
)

data class InventoryReportReceipt(
    val adapterName: String,
    val externalRequestId: String,
    val message: String,
)

/**
 * 平台侧可售数量上报端口（过渡兼容接口，支持按 `(platform, shopCode)` 双维度匹配）。
 */
interface InventoryReporter {
    val platform: SalesPlatform
    val enabled: Boolean
    val adapterName: String
        get() = javaClass.simpleName

    fun supports(platform: SalesPlatform): Boolean = this.platform == platform

    fun supports(platform: SalesPlatform, shopCode: String): Boolean = supports(platform)

    fun report(command: InventoryReportCommand): InventoryReportReceipt
}
