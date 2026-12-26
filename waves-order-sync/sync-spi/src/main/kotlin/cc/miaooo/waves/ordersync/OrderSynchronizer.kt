package cc.miaooo.waves.ordersync

import cc.miaooo.waves.common.enum.SalesPlatform

/**
 * 外部平台订单同步端口（过渡兼容接口，后续 Step 2 将统一收敛至 `PlatformOrderPuller`）。
 */
interface OrderSynchronizer {

    val platform: SalesPlatform

    val enabled: Boolean get() = true

    val intervalMs: Long

    val initialDelayMs: Long get() = 0L

    fun pull(): List<PlatformOrder>

    fun onBatchPublished(orders: List<PlatformOrder>) {}
}
