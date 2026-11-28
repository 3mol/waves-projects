package cc.miaooo.waves.eventing.kafka

import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.header.internals.RecordHeader
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.beans.factory.DisposableBean
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.core.ProducerFactory
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * 专用于 Outbox 投递与 DLT 重放的原始 JSON 发送器。
 *
 * 使用独立 `StringSerializer` 发送已序列化好的 `payload_json`，
 * 避免复用容器 `JsonSerializer` 造成字符串二次转义，同时精准控制 `__TypeId__`、
 * `traceparent` 与 `waves_event_id` 等 Kafka Record Headers。
 */
class RawJsonKafkaSender(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val ownedFactory: DefaultKafkaProducerFactory<String, String>? = null,
) : DisposableBean {

    constructor(baseProducerFactory: ProducerFactory<*, *>) : this(
        buildTemplate(baseProducerFactory),
    )

    private constructor(pair: Pair<KafkaTemplate<String, String>, DefaultKafkaProducerFactory<String, String>>) :
        this(pair.first, pair.second)

    fun sendSync(
        topic: String,
        key: String?,
        payloadJson: String,
        headers: Map<String, String?> = emptyMap(),
        timeoutMs: Long = 10_000L,
    ) {
        val recordHeaders = headers.entries
            .filter { !it.value.isNullOrBlank() }
            .map { RecordHeader(it.key, it.value!!.toByteArray(StandardCharsets.UTF_8)) }
        val record = ProducerRecord<String, String>(topic, null, key, payloadJson, recordHeaders)
        kafkaTemplate.send(record).get(timeoutMs, TimeUnit.MILLISECONDS)
    }

    override fun destroy() {
        ownedFactory?.destroy()
    }

    companion object {
        private fun buildTemplate(
            baseProducerFactory: ProducerFactory<*, *>,
        ): Pair<KafkaTemplate<String, String>, DefaultKafkaProducerFactory<String, String>> {
            val props = HashMap<String, Any>(baseProducerFactory.configurationProperties)
            props[ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG] = StringSerializer::class.java
            props[ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG] = StringSerializer::class.java
            val factory = DefaultKafkaProducerFactory(props, StringSerializer(), StringSerializer())
            return KafkaTemplate(factory) to factory
        }
    }
}
