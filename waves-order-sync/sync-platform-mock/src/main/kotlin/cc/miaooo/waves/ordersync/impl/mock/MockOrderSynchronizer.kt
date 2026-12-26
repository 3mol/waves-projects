package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import org.springframework.stereotype.Component

/**
 * Mock 同步器——按 [MockOrderProperties] 在本地随机生成订单，供联调/压测使用。
 *
 * 为兼容 GraalVM Native Image（Spring AOT 会在构建期固化 `@ConditionalOnProperty`），
 * 这里始终注册为 bean，由运行期 [enabled] 属性（对应 `waves.sync.mock.enabled`，默认 `false`）
 * 决定是否加入调度器。在售平台 SKU 池为空时 `pull()` 返回空列表，不抛异常（等 goods 服务就绪后自动恢复）。
 */
@Component
class MockOrderSynchronizer(
    private val props: MockOrderProperties,
    private val factory: MockOrderFactory,
    private val platformSkuPoolLoader: PlatformSkuPoolLoader,
    private val mockSyncState: MockSyncState = MockSyncState(props),
) : OrderSynchronizer {

    // Mock 同时跨多平台时仍用 INDEPENDENT 作为统计/admin 路由用的「逻辑平台」标识。
    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT

    override val enabled: Boolean get() = props.enabled
    override val intervalMs: Long get() = props.intervalMs
    override val initialDelayMs: Long get() = props.initialDelayMs

    override fun pull(): List<PlatformOrder> {
        if (!mockSyncState.isRunning()) return emptyList()
        val listings = platformSkuPoolLoader.listings()
        if (listings.isEmpty()) return emptyList()
        val count = props.batchSize.coerceAtLeast(1)
        return (1..count).map { factory.build(listings) }
    }
}
