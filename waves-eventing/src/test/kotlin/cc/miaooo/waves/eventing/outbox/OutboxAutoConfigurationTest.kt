package cc.miaooo.waves.eventing.outbox

import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.eventing.EventingAutoConfiguration
import cc.miaooo.waves.eventing.KafkaEventPublisher
import cc.miaooo.waves.eventing.flyway.EventingFlywayAutoConfiguration
import cc.miaooo.waves.eventing.kafka.EventingInfrastructureAutoConfiguration
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.core.ProducerFactory
import java.util.UUID
import java.util.function.Supplier

class OutboxAutoConfigurationTest {

    @Suppress("UNCHECKED_CAST")
    private fun mockProducerFactory(): ProducerFactory<Any, Any> =
        mock(ProducerFactory::class.java) as ProducerFactory<Any, Any>

    @Suppress("UNCHECKED_CAST")
    private fun mockKafkaTemplate(): KafkaTemplate<Any, Any> =
        mock(KafkaTemplate::class.java) as KafkaTemplate<Any, Any>

    private val fullRunner = ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                DataSourceAutoConfiguration::class.java,
                JdbcTemplateAutoConfiguration::class.java,
                DataSourceTransactionManagerAutoConfiguration::class.java,
                EventingFlywayAutoConfiguration::class.java,
                EventingInfrastructureAutoConfiguration::class.java,
                OutboxAutoConfiguration::class.java,
                EventingAutoConfiguration::class.java,
            ),
        )
        .withBean("producerFactory", ProducerFactory::class.java, Supplier { mockProducerFactory() })
        .withBean("kafkaTemplate", KafkaTemplate::class.java, Supplier { mockKafkaTemplate() })

    @Test
    fun `falls back to KafkaEventPublisher when outbox is disabled`() {
        val dbName = "outbox_off_${UUID.randomUUID()}"
        fullRunner
            .withPropertyValues(
                "spring.datasource.url=jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "waves.eventing.outbox.enabled=false",
            )
            .run { context ->
                val publisher = context.getBean(EventPublisher::class.java)
                assertThat(publisher).isInstanceOf(KafkaEventPublisher::class.java)
                assertThat(publisher.isTransactional).isFalse()
                assertThat(context).doesNotHaveBean(OutboxStore::class.java)
                assertThat(context).doesNotHaveBean(OutboxRelay::class.java)
            }
    }

    @Test
    fun `wires OutboxEventPublisher ahead of KafkaEventPublisher when enabled`() {
        val dbName = "outbox_on_${UUID.randomUUID()}"
        fullRunner
            .withPropertyValues(
                "spring.datasource.url=jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "waves.eventing.outbox.enabled=true",
            )
            .run { context ->
                val publisher = context.getBean(EventPublisher::class.java)
                assertThat(publisher).isInstanceOf(OutboxEventPublisher::class.java)
                assertThat(publisher.isTransactional).isTrue()
                assertThat(context).hasSingleBean(OutboxStore::class.java)
                assertThat(context).hasSingleBean(OutboxRelay::class.java)
            }
    }

    @Test
    fun `non-db service without DataSource uses KafkaEventPublisher cleanly`() {
        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    EventingFlywayAutoConfiguration::class.java,
                    EventingInfrastructureAutoConfiguration::class.java,
                    OutboxAutoConfiguration::class.java,
                    EventingAutoConfiguration::class.java,
                ),
            )
            .withBean("producerFactory", ProducerFactory::class.java, Supplier { mockProducerFactory() })
            .withBean("kafkaTemplate", KafkaTemplate::class.java, Supplier { mockKafkaTemplate() })
            .withPropertyValues("waves.eventing.outbox.enabled=false")
            .run { context ->
                assertThat(context.getBean(EventPublisher::class.java)).isInstanceOf(KafkaEventPublisher::class.java)
                assertThat(context).doesNotHaveBean(OutboxStore::class.java)
            }
    }
}
