package cc.miaooo.waves.eventing.kafka

import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import io.micrometer.tracing.Tracer
import io.micrometer.tracing.propagation.Propagator
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.AutoConfigureAfter
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.ProducerFactory

/**
 * 为 Outbox 与 DLT 重放共用的底层设施：
 * - [RawJsonKafkaSender]：基于独立 `StringSerializer` 投递原始 JSON 字节；
 * - [TraceContextCodec]：跨异步边界透传/派生 W3C `traceparent`。
 */
@AutoConfiguration
@AutoConfigureAfter(KafkaAutoConfiguration::class)
@ConditionalOnClass(ProducerFactory::class)
class EventingInfrastructureAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ProducerFactory::class)
    fun rawJsonKafkaSender(producerFactory: ProducerFactory<*, *>): RawJsonKafkaSender =
        RawJsonKafkaSender(producerFactory)

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(Tracer::class, Propagator::class)
    class TracingCodecConfiguration {

        @Bean
        @ConditionalOnMissingBean
        fun traceContextCodec(
            tracerProvider: ObjectProvider<Tracer>,
            propagatorProvider: ObjectProvider<Propagator>,
        ): TraceContextCodec = TraceContextCodec(tracerProvider.ifAvailable, propagatorProvider.ifAvailable)
    }

    @Bean
    @ConditionalOnMissingBean
    fun fallbackTraceContextCodec(): TraceContextCodec = TraceContextCodec(null, null)
}
