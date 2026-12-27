package cc.miaooo.waves.ordersync.report

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.sync.inventory-report.amazon")
data class AmazonInventoryReportProperties(
    var enabled: Boolean = false,
)
