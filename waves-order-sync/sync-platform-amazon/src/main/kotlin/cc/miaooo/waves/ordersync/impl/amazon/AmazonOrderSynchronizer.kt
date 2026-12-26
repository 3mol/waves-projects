package cc.miaooo.waves.ordersync.impl.amazon

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import org.springframework.stereotype.Component

/**
 * Amazon 平台同步器占位实现（零依赖其他平台模块）。
 */
@Component
class AmazonOrderSynchronizer : OrderSynchronizer {

    override val platform: SalesPlatform = SalesPlatform.AMAZON

    override val enabled: Boolean = false

    override val intervalMs: Long = 60_000L

    override fun pull(): List<PlatformOrder> = emptyList()
}
