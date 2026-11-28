package cc.miaooo.waves.eventing

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.slf4j.LoggerFactory
import org.springframework.kafka.core.KafkaTemplate

class KafkaEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, Any>,
    private val meterRegistry: MeterRegistry? = null,
) : EventPublisher {

    private val log = LoggerFactory.getLogger(javaClass)

    override val isTransactional: Boolean = false

    override fun publish(event: DomainEvent<*, *>) {
        val topic = event::class.simpleName
            ?: error("DomainEvent subclass must have a simple class name: ${event::class}")
        val key = event.aggregateId?.toString().orEmpty()
        kafkaTemplate.send(topic, key, event)
            .whenComplete { _, ex ->
                if (ex != null) {
                    // send() 的异步失败（broker 不可达 / delivery timeout / buffer 满）不会抛同步异常，
                    // 必须在回调里记录，否则事件静默丢失。计数器供消费失败率告警使用。
                    log.error(
                        "Kafka 事件发布失败: topic={}, key={}, eventId={}, event={}",
                        topic, key, event.eventId, event::class.simpleName, ex,
                    )
                    meterRegistry?.counter(
                        "waves.event.publish.failure",
                        Tags.of("topic", topic),
                    )?.increment()
                    meterRegistry?.counter(
                        "waves.event.publish",
                        Tags.of("topic", topic, "outcome", "failure"),
                    )?.increment()
                } else {
                    meterRegistry?.counter(
                        "waves.event.publish",
                        Tags.of("topic", topic, "outcome", "success"),
                    )?.increment()
                }
            }
    }
}
