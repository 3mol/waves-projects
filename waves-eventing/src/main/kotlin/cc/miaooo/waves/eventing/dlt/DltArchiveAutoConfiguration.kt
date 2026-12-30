package cc.miaooo.waves.eventing.dlt

import cc.miaooo.waves.eventing.flyway.DltSchemaMigrator
import cc.miaooo.waves.eventing.flyway.EventingFlywayAutoConfiguration
import cc.miaooo.waves.eventing.kafka.EventingInfrastructureAutoConfiguration
import cc.miaooo.waves.eventing.kafka.RawJsonKafkaSender
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import com.fasterxml.jackson.databind.ObjectMapper
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer
import org.springframework.kafka.support.JacksonUtils
import javax.sql.DataSource

/**
 * DLT 死信归档与重放自动装配：
 * 当 `waves.eventing.dlt.archive.enabled=true` 且具备 JDBC / Kafka 基础设施时装配
 * [DltArchiveStore]、[DltReplayService]、[DltArchiveListener] 与 [DltArchiveListenerLifecycle]。
 */
@AutoConfiguration(
    after = [
        DataSourceAutoConfiguration::class,
        JdbcTemplateAutoConfiguration::class,
        KafkaAutoConfiguration::class,
        EventingFlywayAutoConfiguration::class,
        EventingInfrastructureAutoConfiguration::class,
    ],
)
@ConditionalOnClass(
    name = [
        "org.springframework.jdbc.core.JdbcTemplate",
        "javax.sql.DataSource",
        "org.springframework.kafka.core.ConsumerFactory",
        "org.springframework.kafka.listener.ConcurrentMessageListenerContainer",
    ],
)
@ConditionalOnProperty(name = ["waves.eventing.dlt.archive.enabled"], havingValue = "true")
@EnableConfigurationProperties(DltArchiveProperties::class)
class DltArchiveAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(
        JdbcTemplate::class,
        DataSource::class,
        ConsumerFactory::class,
        ConcurrentMessageListenerContainer::class,
    )
    @ConditionalOnBean(DataSource::class, JdbcTemplate::class)
    class JdbcDltArchiveConfiguration {

        @Bean
        @ConditionalOnMissingBean
        fun dltArchiveStore(
            jdbcTemplate: JdbcTemplate,
            dltSchemaMigrator: ObjectProvider<DltSchemaMigrator>,
            properties: DltArchiveProperties,
            meterRegistryProvider: ObjectProvider<MeterRegistry>,
        ): DltArchiveStore {
            // 保证 dead_letter_event DDL 先于 Store/Gauge 就绪
            dltSchemaMigrator.ifAvailable
            val store = JdbcDltArchiveStore(jdbcTemplate)
            val meterRegistry = meterRegistryProvider.ifAvailable
            if (meterRegistry != null) {
                val originalTopics = properties.topics
                    .map { DltArchiveListener.stripDltSuffix(it.trim()) }
                    .filter { it.isNotEmpty() }
                    .distinct()
                for (origTopic in originalTopics) {
                    Gauge.builder("waves.event.dlt.open.count", store) { s ->
                        runCatching { s.countOpenByOriginalTopic(origTopic).toDouble() }.getOrDefault(0.0)
                    }.tag("topic", origTopic).register(meterRegistry)
                }
            }
            return store
        }

        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnBean(RawJsonKafkaSender::class)
        fun dltReplayService(
            dltArchiveStore: DltArchiveStore,
            rawJsonKafkaSender: RawJsonKafkaSender,
            traceContextCodec: TraceContextCodec,
            properties: DltArchiveProperties,
            meterRegistryProvider: ObjectProvider<MeterRegistry>,
        ): DltReplayService = DltReplayService(
            store = dltArchiveStore,
            rawSender = rawJsonKafkaSender,
            traceContextCodec = traceContextCodec,
            timeoutMs = properties.replayTimeoutMs,
            meterRegistry = meterRegistryProvider.ifAvailable,
        )

        @Bean
        @ConditionalOnMissingBean
        fun dltArchiveListener(
            dltArchiveStore: DltArchiveStore,
            properties: DltArchiveProperties,
            @Value("\${spring.kafka.consumer.group-id:\${spring.application.name:unknown}}") defaultGroup: String,
            objectMapperProvider: ObjectProvider<ObjectMapper>,
        ): DltArchiveListener {
            val serviceGroup = properties.consumerGroup.trim().ifBlank { defaultGroup.trim() }.ifBlank { "unknown" }
            return DltArchiveListener(
                store = dltArchiveStore,
                serviceConsumerGroup = serviceGroup,
                objectMapper = objectMapperProvider.getIfAvailable { JacksonUtils.enhancedObjectMapper() },
                allowedConsumerGroups = properties.allowedConsumerGroups
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet(),
            )
        }

        @Bean
        @ConditionalOnMissingBean
        @ConditionalOnBean(ConsumerFactory::class)
        fun dltArchiveListenerLifecycle(
            consumerFactory: ConsumerFactory<*, *>,
            dltArchiveListener: DltArchiveListener,
            properties: DltArchiveProperties,
            @Value("\${spring.kafka.consumer.group-id:\${spring.application.name:unknown}}") defaultGroup: String,
        ): DltArchiveListenerLifecycle = DltArchiveListenerLifecycle(
            baseConsumerFactory = consumerFactory,
            listener = dltArchiveListener,
            properties = properties,
            defaultConsumerGroup = defaultGroup,
        )
    }
}
