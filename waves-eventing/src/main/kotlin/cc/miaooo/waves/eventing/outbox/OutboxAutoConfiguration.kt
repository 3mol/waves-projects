package cc.miaooo.waves.eventing.outbox

import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.eventing.EventingAutoConfiguration
import cc.miaooo.waves.eventing.flyway.EventingFlywayAutoConfiguration
import cc.miaooo.waves.eventing.flyway.OutboxSchemaMigrator
import cc.miaooo.waves.eventing.kafka.EventingInfrastructureAutoConfiguration
import cc.miaooo.waves.eventing.kafka.RawJsonKafkaSender
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import com.fasterxml.jackson.databind.ObjectMapper
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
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
import org.springframework.kafka.support.JacksonUtils
import org.springframework.transaction.PlatformTransactionManager
import javax.sql.DataSource

/**
 * Transactional Outbox 自动装配（先于 [EventingAutoConfiguration] 加载）：
 * 当 `waves.eventing.outbox.enabled=true` 且存在持久化 JDBC/事务管理器/Kafka 发送能力时，
 * 注册 [OutboxEventPublisher] 接管 [EventPublisher]，使 [EventingAutoConfiguration] 的直发实现让位。
 */
@AutoConfiguration(
    before = [EventingAutoConfiguration::class],
    after = [
        DataSourceAutoConfiguration::class,
        JdbcTemplateAutoConfiguration::class,
        KafkaAutoConfiguration::class,
        EventingFlywayAutoConfiguration::class,
        EventingInfrastructureAutoConfiguration::class,
    ],
    afterName = [
        "org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration",
        "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration",
        "org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration",
    ],
)
@ConditionalOnClass(
    name = [
        "org.springframework.jdbc.core.JdbcTemplate",
        "javax.sql.DataSource",
        "org.springframework.kafka.core.KafkaTemplate",
        "org.springframework.transaction.PlatformTransactionManager",
    ],
)
@ConditionalOnProperty(name = ["waves.eventing.outbox.enabled"], havingValue = "true")
@EnableConfigurationProperties(OutboxProperties::class)
class OutboxAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(JdbcTemplate::class, DataSource::class, PlatformTransactionManager::class)
    @ConditionalOnBean(DataSource::class, JdbcTemplate::class, PlatformTransactionManager::class, RawJsonKafkaSender::class)
    class JdbcOutboxConfiguration {

        @Bean
        @ConditionalOnMissingBean
        fun outboxStore(
            jdbcTemplate: JdbcTemplate,
            outboxSchemaMigrator: ObjectProvider<OutboxSchemaMigrator>,
        ): OutboxStore {
            // 保证 outbox_event DDL 已先于 Store/Gauge/Relay 就绪
            outboxSchemaMigrator.ifAvailable
            return JdbcOutboxStore(jdbcTemplate)
        }

        @Bean
        @ConditionalOnMissingBean
        fun outboxRelay(
            outboxStore: OutboxStore,
            rawJsonKafkaSender: RawJsonKafkaSender,
            transactionManager: PlatformTransactionManager,
            traceContextCodec: TraceContextCodec,
            properties: OutboxProperties,
            meterRegistryProvider: ObjectProvider<MeterRegistry>,
        ): OutboxRelay {
            val meterRegistry = meterRegistryProvider.ifAvailable
            if (meterRegistry != null) {
                Gauge.builder("waves.outbox.pending.count", outboxStore) { store ->
                    runCatching { store.countByStatus(OutboxStatus.PENDING).toDouble() }.getOrDefault(0.0)
                }.tag("status", OutboxStatus.PENDING.name).register(meterRegistry)

                Gauge.builder("waves.outbox.pending.count", outboxStore) { store ->
                    runCatching { store.countByStatus(OutboxStatus.DEAD).toDouble() }.getOrDefault(0.0)
                }.tag("status", OutboxStatus.DEAD.name).register(meterRegistry)

                Gauge.builder("waves.outbox.oldest.pending.age.seconds", outboxStore) { store ->
                    runCatching { store.oldestPendingAgeSeconds().toDouble() }.getOrDefault(0.0)
                }.register(meterRegistry)
            }
            return OutboxRelay(
                outboxStore = outboxStore,
                rawSender = rawJsonKafkaSender,
                transactionManager = transactionManager,
                traceContextCodec = traceContextCodec,
                properties = properties,
                meterRegistry = meterRegistry,
            )
        }

        @Bean
        @ConditionalOnMissingBean(EventPublisher::class)
        fun outboxEventPublisher(
            outboxStore: OutboxStore,
            objectMapperProvider: ObjectProvider<ObjectMapper>,
            traceContextCodec: TraceContextCodec,
            outboxRelay: OutboxRelay,
            meterRegistryProvider: ObjectProvider<MeterRegistry>,
        ): EventPublisher = OutboxEventPublisher(
            outboxStore = outboxStore,
            objectMapper = objectMapperProvider.getIfAvailable { JacksonUtils.enhancedObjectMapper() },
            traceContextCodec = traceContextCodec,
            relay = outboxRelay,
            meterRegistry = meterRegistryProvider.ifAvailable,
        )
    }
}
