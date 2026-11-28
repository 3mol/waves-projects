package cc.miaooo.waves.eventing

import io.micrometer.core.instrument.MeterRegistry
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.FixedBackOff

@AutoConfiguration
@ConditionalOnClass(CommonErrorHandler::class, KafkaTemplate::class)
@ConditionalOnProperty(name = ["waves.eventing.consumer.enabled"], havingValue = "true")
class EventingConsumerAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler::class)
    fun domainEventErrorHandler(
        kafkaTemplate: KafkaTemplate<*, *>,
        meterRegistryProvider: ObjectProvider<MeterRegistry>,
    ): CommonErrorHandler = domainEventErrorHandler(kafkaTemplate, meterRegistryProvider.ifAvailable)

    fun domainEventErrorHandler(
        kafkaTemplate: KafkaTemplate<*, *>,
        meterRegistry: MeterRegistry? = null,
    ): CommonErrorHandler {
        @Suppress("UNCHECKED_CAST")
        val template = kafkaTemplate as KafkaTemplate<Any, Any>
        val recoverer = MeteredDeadLetterPublishingRecoverer(template, meterRegistry)
        return DefaultErrorHandler(recoverer, FixedBackOff(1000, 3))
    }

    private class MeteredDeadLetterPublishingRecoverer(
        template: KafkaTemplate<Any, Any>,
        private val meterRegistry: MeterRegistry?,
    ) : DeadLetterPublishingRecoverer(template) {
        override fun accept(record: ConsumerRecord<*, *>, consumer: Consumer<*, *>?, exception: Exception) {
            super.accept(record, consumer, exception)
            val rootCause = generateSequence<Throwable>(exception) { it.cause }.last()
            meterRegistry?.counter(
                "waves.event.dlt.published",
                "original_topic", record.topic(),
                "exception", rootCause.javaClass.simpleName,
            )?.increment()
        }
    }
}
