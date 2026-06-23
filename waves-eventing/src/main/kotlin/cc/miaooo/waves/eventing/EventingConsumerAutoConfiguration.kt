package cc.miaooo.waves.eventing

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.util.backoff.FixedBackOff

@AutoConfiguration
@ConditionalOnClass(CommonErrorHandler::class, KafkaTemplate::class)
@ConditionalOnProperty(name = ["waves.eventing.consumer.enabled"], havingValue = "true")
class EventingConsumerAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler::class)
    fun domainEventErrorHandler(kafkaTemplate: KafkaTemplate<*, *>): CommonErrorHandler {
        @Suppress("UNCHECKED_CAST")
        val template = kafkaTemplate as KafkaTemplate<Any, Any>
        val recoverer = DeadLetterPublishingRecoverer(template)
        return DefaultErrorHandler(recoverer, FixedBackOff(1000, 3))
    }
}
