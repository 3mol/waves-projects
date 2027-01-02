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

    /** 预声明该服务通过 Outbox 发布的 Topic 列表（用于运维清单动态发现与前端筛选提示）。 */
    var topics: List<String> = emptyList()
}
