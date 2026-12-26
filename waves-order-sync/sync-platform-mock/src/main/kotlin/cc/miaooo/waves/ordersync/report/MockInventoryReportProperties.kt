package cc.miaooo.waves.ordersync.report

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.sync.inventory-report.mock")
data class MockInventoryReportProperties(
    var enabled: Boolean = false,
    var failPlatformSkus: List<String> = emptyList(),
)
