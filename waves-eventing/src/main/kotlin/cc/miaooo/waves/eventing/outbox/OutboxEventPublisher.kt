package cc.miaooo.waves.eventing.outbox

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import com.fasterxml.jackson.databind.ObjectMapper
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * 基于 Transactional Outbox 的事件发布器。
 *
 * 在当前业务事务内同步写入 `outbox_event`（共享 `JpaTransactionManager` 绑定的同一 JDBC 连接），
 * 并在 `afterCommit()` 阶段异步唤醒 [OutboxRelay] 立即投递，兼顾原子落库与低延迟。
 */
class OutboxEventPublisher(
    private val outboxStore: OutboxStore,
    private val objectMapper: ObjectMapper,
    private val traceContextCodec: TraceContextCodec,
    private val relay: OutboxRelay? = null,
    private val meterRegistry: MeterRegistry? = null,
) : EventPublisher {

    override val isTransactional: Boolean = true

    override fun publish(event: DomainEvent<*, *>) {
        val topic = event::class.simpleName
            ?: error("DomainEvent subclass must have a simple class name: ${event::class}")
        val eventType = event::class.java.name
        val key = event.aggregateId?.toString().orEmpty()
        val payloadJson = objectMapper.writeValueAsString(event)
        val traceparent = traceContextCodec.captureTraceparent()

        outboxStore.insert(
            NewOutboxEvent(
                eventId = event.eventId,
                topic = topic,
                eventKey = key,
                eventType = eventType,
                payloadJson = payloadJson,
                traceparent = traceparent,
            ),
        )
        meterRegistry?.counter("waves.outbox.enqueued", Tags.of("topic", topic))?.increment()

        if (relay != null) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(
                    object : TransactionSynchronization {
                        override fun afterCommit() {
                            relay.signalDispatch()
                        }
                    },
                )
            } else {
                relay.signalDispatch()
            }
        }
    }
}
