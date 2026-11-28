package cc.miaooo.waves.eventing.dlt

import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.apache.kafka.common.serialization.StringDeserializer
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.listener.MessageListener
import org.springframework.util.backoff.FixedBackOff

/**
 * 管理 DLT 归档消费容器生命周期：
 * - 强制使用 `ByteArrayDeserializer`，不受业务 `spring.json.*` 反序列化配置干扰；
 * - 独立消费组 `dlt-archiver-<serviceGroup>`；
 * - 显式配置仅重试不转发 DLT 的 [DefaultErrorHandler]，严防 `*-dlt-dlt` 无限循环。
 */
class DltArchiveListenerLifecycle(
    baseConsumerFactory: ConsumerFactory<*, *>,
    private val listener: DltArchiveListener,
    properties: DltArchiveProperties,
    defaultConsumerGroup: String,
) : SmartLifecycle {

    private val log = LoggerFactory.getLogger(javaClass)
    private val container: ConcurrentMessageListenerContainer<String, ByteArray>?

    init {
        val topics = properties.topics.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (topics.isEmpty()) {
            container = null
        } else {
            val serviceGroup = properties.consumerGroup.trim().ifBlank { defaultConsumerGroup.trim() }.ifBlank { "unknown" }
            val archiveGroupId = "dlt-archiver-$serviceGroup"

            val props = HashMap<String, Any>(baseConsumerFactory.configurationProperties)
            props.keys.removeIf { it.startsWith("spring.json.") || it.startsWith("spring.deserializer.") }
            props[ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG] = StringDeserializer::class.java
            props[ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG] = ByteArrayDeserializer::class.java
            props[ConsumerConfig.GROUP_ID_CONFIG] = archiveGroupId
            props[ConsumerConfig.AUTO_OFFSET_RESET_CONFIG] = "earliest"

            val dltConsumerFactory = DefaultKafkaConsumerFactory(props, StringDeserializer(), ByteArrayDeserializer())
            val containerProps = ContainerProperties(*topics.toTypedArray()).apply {
                groupId = archiveGroupId
                isMissingTopicsFatal = false
                messageListener = MessageListener<String, ByteArray> { record ->
                    listener.onDltRecord(record)
                }
            }
            container = ConcurrentMessageListenerContainer(dltConsumerFactory, containerProps).apply {
                // DLT 归档失败只本地重试，绝不再转发到 *-dlt-dlt
                commonErrorHandler = DefaultErrorHandler(FixedBackOff(2000L, 3L))
            }
            log.info("初始化 DLT 归档监听容器: group={}, topics={}", archiveGroupId, topics)
        }
    }

    override fun start() {
        container?.start()
    }

    override fun stop() {
        container?.stop()
    }

    override fun stop(callback: Runnable) {
        val c = container
        if (c != null) {
            c.stop(callback)
        } else {
            callback.run()
        }
    }

    override fun isRunning(): Boolean = container?.isRunning == true

    override fun isAutoStartup(): Boolean = true

    override fun getPhase(): Int = Int.MAX_VALUE - 500
}
