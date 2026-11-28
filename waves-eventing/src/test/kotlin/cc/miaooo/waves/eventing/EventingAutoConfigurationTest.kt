package cc.miaooo.waves.eventing

import cc.miaooo.waves.common.event.EventPublisher
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerRecord
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.MessageListenerContainer
import java.util.concurrent.CompletableFuture
import java.util.function.Supplier

/**
 * 两个 auto-configuration 的装配契约单测（#26）：
 * - EventingAutoConfiguration：有 KafkaTemplate 才装配 KafkaEventPublisher，业务方自定义 EventPublisher 优先；
 * - EventingConsumerAutoConfiguration：仅 waves.eventing.consumer.enabled=true 时装配
 *   DefaultErrorHandler（重试后经 DeadLetterPublishingRecoverer 发 DLT），业务方自定义 CommonErrorHandler 优先。
 *
 * KafkaEventPublisher 的发布行为已由 KafkaEventPublisherTest 覆盖（#32），此处只补装配面。
 */
class EventingAutoConfigurationTest {

    @Suppress("UNCHECKED_CAST")
    private fun mockTemplate(): KafkaTemplate<Any, Any> =
        mock(KafkaTemplate::class.java) as KafkaTemplate<Any, Any>

    private val runner = ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(EventingAutoConfiguration::class.java, EventingConsumerAutoConfiguration::class.java),
        )

    // ---- EventingAutoConfiguration：EventPublisher ----

    @Test
    fun `publisher backs off without KafkaTemplate bean`() {
        runner.run { context ->
            assertThat(context).doesNotHaveBean(EventPublisher::class.java)
        }
    }

    @Test
    fun `publisher wires KafkaEventPublisher when KafkaTemplate present`() {
        runner
            .withBean("kafkaTemplate", KafkaTemplate::class.java, Supplier { mockTemplate() })
            .run { context ->
                assertThat(context).hasSingleBean(EventPublisher::class.java)
                assertThat(context.getBean(EventPublisher::class.java)).isInstanceOf(KafkaEventPublisher::class.java)
            }
    }

    @Test
    fun `user-defined EventPublisher wins over auto-configuration`() {
        val custom = object : EventPublisher {
            override fun publish(event: cc.miaooo.waves.common.event.DomainEvent<*, *>) = Unit
        }
        runner
            .withBean("kafkaTemplate", KafkaTemplate::class.java, Supplier { mockTemplate() })
            .withBean("customPublisher", EventPublisher::class.java, Supplier { custom })
            .run { context ->
                assertThat(context).hasSingleBean(EventPublisher::class.java)
                assertThat(context.getBean(EventPublisher::class.java)).isSameAs(custom)
            }
    }

    // ---- EventingConsumerAutoConfiguration：消费端错误处理器 ----

    @Test
    fun `consumer error handler backs off by default`() {
        runner
            .withBean("kafkaTemplate", KafkaTemplate::class.java, Supplier { mockTemplate() })
            .run { context ->
                // 未开 waves.eventing.consumer.enabled 时不装配——不强制所有消费方走 DLT 约定
                assertThat(context).doesNotHaveBean(CommonErrorHandler::class.java)
            }
    }

    @Test
    fun `consumer error handler wires DefaultErrorHandler when enabled`() {
        runner
            .withBean("kafkaTemplate", KafkaTemplate::class.java, Supplier { mockTemplate() })
            .withPropertyValues("waves.eventing.consumer.enabled=true")
            .run { context ->
                assertThat(context).hasSingleBean(CommonErrorHandler::class.java)
                assertThat(context.getBean(CommonErrorHandler::class.java)).isInstanceOf(DefaultErrorHandler::class.java)
            }
    }

    @Test
    fun `consumer error handler attached DLT recoverer publishes to DLT topic`() {
        val template = mockTemplate()
        // matcher 已由 any() 注册，传入值无关紧要（any(Class) 返回 null，Kotlin 非空参数需占位值）
        @Suppress("UNCHECKED_CAST")
        val anyRecord: ProducerRecord<Any, Any> =
            any(ProducerRecord::class.java) as? ProducerRecord<Any, Any>
                ?: ProducerRecord("placeholder", 0, "k", "v")
        `when`(template.send(anyRecord))
            .thenReturn(CompletableFuture.completedFuture(null))

        val handler = EventingConsumerAutoConfiguration().domainEventErrorHandler(template)
        assertThat(handler).isInstanceOf(DefaultErrorHandler::class.java)

        // FixedBackOff(1000, 3)：前 3 次调用返回 false（重试中，各 backoff 1s），
        // 第 4 次耗尽后进入 recoverer，发布到 <topic>-dlt 同分区（spring-kafka 3.x 命名）并返回 true
        val failed = ConsumerRecord("in-topic", 2, 7L, "key-1", "value-1")
        val consumer = mock(org.apache.kafka.clients.consumer.Consumer::class.java)
        val container = mock(MessageListenerContainer::class.java)
        val boom = RuntimeException("boom") // 同一实例：异常变更会重置 backoff 状态
        var recovered = false
        repeat(4) {
            if (!recovered) {
                recovered = handler.handleOne(boom, failed, consumer, container)
            }
        }
        assertThat(recovered).isTrue()

        @Suppress("UNCHECKED_CAST")
        val dltCaptor = org.mockito.ArgumentCaptor.forClass(ProducerRecord::class.java)
            as org.mockito.ArgumentCaptor<ProducerRecord<Any, Any>>
        verify(template).send(dltCaptor.capture())
        // DLT topic 命名（<topic>-dlt）+ 消息体来自失败记录
        assertThat(dltCaptor.value.topic()).isEqualTo("in-topic-dlt")
        assertThat(dltCaptor.value.value()).isEqualTo("value-1")
    }

    @Test
    fun `consumer error handler DLT recoverer increments waves_event_dlt_published metric`() {
        val template = mockTemplate()
        @Suppress("UNCHECKED_CAST")
        val anyRecord: ProducerRecord<Any, Any> =
            any(ProducerRecord::class.java) as? ProducerRecord<Any, Any>
                ?: ProducerRecord("placeholder", 0, "k", "v")
        `when`(template.send(anyRecord))
            .thenReturn(CompletableFuture.completedFuture(null))

        val registry = SimpleMeterRegistry()
        val handler = EventingConsumerAutoConfiguration().domainEventErrorHandler(template, registry)
        val failed = ConsumerRecord("PlatformOrderReceived", 0, 1L, "PORD-1", "payload")
        val consumer = mock(org.apache.kafka.clients.consumer.Consumer::class.java)
        val container = mock(MessageListenerContainer::class.java)
        val boom = RuntimeException("wrapper", IllegalStateException("root cause"))
        var recovered = false
        repeat(4) {
            if (!recovered) {
                recovered = handler.handleOne(boom, failed, consumer, container)
            }
        }
        assertThat(recovered).isTrue()
        assertThat(
            registry.counter(
                "waves.event.dlt.published",
                "original_topic", "PlatformOrderReceived",
                "exception", "IllegalStateException",
            ).count(),
        ).isEqualTo(1.0)
    }

    @Test
    fun `user-defined CommonErrorHandler wins even when enabled`() {
        val custom = mock(CommonErrorHandler::class.java)
        runner
            .withBean("kafkaTemplate", KafkaTemplate::class.java, Supplier { mockTemplate() })
            .withBean("customErrorHandler", CommonErrorHandler::class.java, Supplier { custom })
            .withPropertyValues("waves.eventing.consumer.enabled=true")
            .run { context ->
                assertThat(context).hasSingleBean(CommonErrorHandler::class.java)
                assertThat(context.getBean(CommonErrorHandler::class.java)).isSameAs(custom)
            }
    }
}
