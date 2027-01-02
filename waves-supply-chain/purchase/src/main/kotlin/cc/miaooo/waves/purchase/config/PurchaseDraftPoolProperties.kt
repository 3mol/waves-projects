package cc.miaooo.waves.purchase.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 采购草稿池配置属性。
 * 可通过环境变量 `WAVES_PURCHASE_STOCK_WARN_THRESHOLD` 覆盖高库存提示阈值（默认 10）。
 */
@ConfigurationProperties(prefix = "waves.purchase")
data class PurchaseDraftPoolProperties(
    var stockWarnThreshold: Int = 10,
)
