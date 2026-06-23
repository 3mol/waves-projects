package cc.miaooo.waves.eventing

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component

@Component
class KafkaEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, Any>
) : EventPublisher {

    override fun publish(event: DomainEvent<*, *>) {
        val topic = event::class.simpleName
            ?: error("DomainEvent subclass must have a simple class name: ${event::class}")
        val key = event.aggregateId?.toString().orEmpty()
        kafkaTemplate.send(topic, key, event)
    }
}
