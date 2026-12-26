package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import org.springframework.boot.context.properties.ConfigurationProperties
import java.math.BigDecimal

/**
 * Mock 同步器的配置项，前缀 `waves.sync.mock`。
 *
 * 控制三类行为：
 * 1. **节奏**：[enabled] / [intervalMs] / [initialDelayMs] / [batchSize]
 * 2. **数据来源**：[platforms] / [skuPool]（空则从 goods 服务拉在售平台 SKU，见 [PlatformSkuPoolLoader]）/ [skuRefreshMs]
 * 3. **数值范围**：[priceMin]/[priceMax]、[qtyMin]/[qtyMax]、[itemsPerOrderMin]/[itemsPerOrderMax]
 *
 * 默认 `enabled=false`——Mock 同步器不在生产环境自动启动，需显式开启。
 */
@ConfigurationProperties(prefix = "waves.sync.mock")
data class MockOrderProperties(
    var enabled: Boolean = false,
    var autoStart: Boolean = true,
    var intervalMs: Long = 5000L,
    var initialDelayMs: Long = 0L,
    var batchSize: Int = 1,
    var platforms: List<SalesPlatform> = listOf(SalesPlatform.INDEPENDENT),
    var defaultShopCode: String = "WAVESSHOP",
    var skuPool: List<String> = emptyList(),
    var skuRefreshMs: Long = 60_000L,
    var priceMin: BigDecimal = BigDecimal.TEN,
    var priceMax: BigDecimal = BigDecimal(1000),
    var qtyMin: Int = 1,
    var qtyMax: Int = 5,
    var itemsPerOrderMin: Int = 1,
    var itemsPerOrderMax: Int = 3,
    var codePrefix: String = "MOCK-",
)
