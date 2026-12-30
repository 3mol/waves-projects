package cc.miaooo.waves.eventing.dlt

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.eventing.dlt.archive")
class DltArchiveProperties {
    /** 是否启用 DLT 死信消费归档与重放基础设施（仅在 `db` profile 的消费服务启用）。 */
    var enabled: Boolean = false

    /** 订阅的死信 Topic 列表，如 `PlatformOrderReceived-dlt`。 */
    var topics: List<String> = emptyList()

    /** 覆写所属业务消费组名称；为空时默认读取 `spring.kafka.consumer.group-id`。 */
    var consumerGroup: String = ""

    /** 多域合并服务允许归档的业务消费组白名单；为空时退化为仅匹配 consumerGroup / spring.kafka.consumer.group-id。 */
    var allowedConsumerGroups: List<String> = emptyList()

    /** 单条死信重放发送 Kafka 同步等待超时（毫秒）。 */
    var replayTimeoutMs: Long = 10_000L
}
