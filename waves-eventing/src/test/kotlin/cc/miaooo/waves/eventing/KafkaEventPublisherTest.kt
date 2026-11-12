package cc.miaooo.waves.eventing

import cc.miaooo.waves.common.event.DomainEvent
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.springframework.kafka.core.KafkaTemplate
import java.util.concurrent.CompletableFuture

/**
 * 不连 broker：mock KafkaTemplate 的 send Future，验证发布端对异步失败
 * 的可观测行为（error 日志路径 + 失败计数），以及同步异常仍然上抛。
 */
class KafkaEventPublisherTest {

    private val kafkaTemplate: KafkaTemplate<String, Any> = mock(KafkaTemplate::class.java) as KafkaTemplate<String, Any>

    private class TestEvent(
        override val aggregateId: String,
        override val payload: String,
    ) : DomainEvent<String, String>()

    @Test
    fun `async send failure increments failure counter`() {
        val registry = SimpleMeterRegistry()
        `when`(kafkaTemplate.send(anyString(), anyString(), any()))
            .thenReturn(CompletableFuture.failedFuture(RuntimeException("broker unreachable")))
        val publisher = KafkaEventPublisher(kafkaTemplate, registry)

        publisher.publish(TestEvent("agg-1", "p"))

        assertThat(registry.counter("waves.event.publish.failure", "topic", "TestEvent").count())
            .isEqualTo(1.0)
    }

    @Test
    fun `successful send does not increment failure counter`() {
        val registry = SimpleMeterRegistry()
        `when`(kafkaTemplate.send(anyString(), anyString(), any()))
            .thenReturn(CompletableFuture.completedFuture(null))
        val publisher = KafkaEventPublisher(kafkaTemplate, registry)

        publisher.publish(TestEvent("agg-1", "p"))

        assertThat(registry.find("waves.event.publish.failure").counter()).isNull()
    }

    @Test
    fun `no meter registry still tolerates async failure`() {
        `when`(kafkaTemplate.send(anyString(), anyString(), any()))
            .thenReturn(CompletableFuture.failedFuture(RuntimeException("broker unreachable")))
        val publisher = KafkaEventPublisher(kafkaTemplate, meterRegistry = null)

        // 不抛异常——异步失败靠日志与计数器暴露，不影响调用方主流程
        publisher.publish(TestEvent("agg-1", "p"))
    }

    @Test
    fun `synchronous send exception still propagates`() {
        `when`(kafkaTemplate.send(anyString(), anyString(), any()))
            .thenThrow(IllegalStateException("sync send failure"))
        val publisher = KafkaEventPublisher(kafkaTemplate)

        assertThatThrownBy { publisher.publish(TestEvent("agg-1", "p")) }
            .isInstanceOf(IllegalStateException::class.java)
    }
}
