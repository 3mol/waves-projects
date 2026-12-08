package cc.miaooo.waves.ordersync.report

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.sync.inventory-report")
data class InventoryReportProperties(
    var mock: MockProperties = MockProperties(),
    var amazon: AmazonProperties = AmazonProperties(),
) {
    data class MockProperties(
        var enabled: Boolean = false,
        var failPlatformSkus: List<String> = emptyList(),
    )

    data class AmazonProperties(
        var enabled: Boolean = false,
    )
}
