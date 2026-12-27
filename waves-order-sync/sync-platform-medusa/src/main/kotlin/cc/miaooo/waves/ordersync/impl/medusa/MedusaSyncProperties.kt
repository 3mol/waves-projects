package cc.miaooo.waves.ordersync.impl.medusa

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component

@Component
@ConfigurationProperties(prefix = "waves.sync.medusa")
class MedusaSyncProperties {
    var enabled: Boolean = false
    var baseUrl: String = "http://localhost:9000"
    var apiKey: String = ""
    var shopCode: String = "MEDUSA"
    var codePrefix: String = "MEDUSA-"
    var intervalMs: Long = 15_000L
    var initialDelayMs: Long = 5_000L
    var productSyncEnabled: Boolean = true
    var productIntervalMs: Long = 60_000L
    var productInitialDelayMs: Long = 10_000L
    var locationId: String = ""
    var pageSize: Int = 50
    var maxPagesPerTick: Int = 10
    var lookbackSeconds: Long = 5L
    var allowedPaymentStatuses: List<String> = listOf("authorized", "captured", "partially_captured")
    var connectTimeoutMs: Long = 5_000L
    var readTimeoutMs: Long = 10_000L
}
