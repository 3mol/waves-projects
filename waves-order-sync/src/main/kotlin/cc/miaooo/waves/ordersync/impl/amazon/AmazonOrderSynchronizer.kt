package cc.miaooo.waves.ordersync.impl.amazon

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.impl.mock.MockOrderFactory
import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import cc.miaooo.waves.ordersync.impl.mock.PlatformSkuPoolLoader
import org.springframework.stereotype.Component

/**
 * Amazon 平台同步器占位实现。
 *
 * 当前 `pull()` 直接返回空列表，仅用于演示「新增平台 = 新增一个 [OrderSynchronizer] bean」的扩展机制。
 * 真正接入时替换 `pull()` 内部为 Amazon SP-API 调用 + 把原始订单映射为 [PlatformOrder]。
 */
@Component
class AmazonOrderSynchronizer(
    private val props: MockOrderProperties,
    private val factory: MockOrderFactory,
    private val platformSkuPoolLoader: PlatformSkuPoolLoader,
) : OrderSynchronizer {

    override val platform: SalesPlatform = SalesPlatform.AMAZON

    override val intervalMs: Long get() = props.intervalMs
    override val initialDelayMs: Long get() = props.initialDelayMs

    override fun pull(): List<PlatformOrder> {
        return emptyList()
    }
}
