package cc.miaooo.waves.eventing.outbox

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.eventing.outbox")
class OutboxProperties {
    var enabled: Boolean = false
    var pollIntervalMs: Long = 1000L
    var batchSize: Int = 50
    var maxRetries: Int = 10
    var sendTimeoutMs: Long = 10_000L
    var retentionDays: Long = 7L
    var cleanupIntervalMs: Long = 3_600_000L
}
