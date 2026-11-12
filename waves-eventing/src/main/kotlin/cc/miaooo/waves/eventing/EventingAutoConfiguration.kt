package cc.miaooo.waves.eventing

import cc.miaooo.waves.common.event.EventPublisher
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.AutoConfigureAfter
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.kafka.core.KafkaTemplate

@AutoConfiguration
@AutoConfigureAfter(KafkaAutoConfiguration::class)
@ConditionalOnClass(EventPublisher::class, KafkaTemplate::class)
@ConditionalOnBean(KafkaTemplate::class)
class EventingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(EventPublisher::class)
    fun kafkaEventPublisher(
        kafkaTemplate: KafkaTemplate<String, Any>,
        meterRegistry: ObjectProvider<MeterRegistry>,
    ): EventPublisher = KafkaEventPublisher(kafkaTemplate, meterRegistry.ifAvailable)
}
