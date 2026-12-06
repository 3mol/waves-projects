package cc.miaooo.waves.logging.kafka

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import cc.miaooo.waves.logging.support.TopicExclusionMatcher
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.listener.ListenerExecutionFailedException
import org.springframework.kafka.listener.RecordInterceptor
import java.time.Clock
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * 单条 Kafka 消息消费日志拦截器：
 * - 使用目标 Listener 类 Logger 打印 topic、partition、offset、group、key、handler、请求时间、耗时、结果与脱敏载荷；
 * - 正常/异常均计算耗时，异常时拆包 [ListenerExecutionFailedException] 获取根因异常。
 */
class KafkaListenerLoggingRecordInterceptor(
    private val target: KafkaListenerTarget,
    private val containerGroupId: String?,
    private val properties: WavesLoggingProperties,
    private val topicMatcher: TopicExclusionMatcher,
    private val formatter: LogPayloadFormatter,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val nanoTimeSupplier: () -> Long = System::nanoTime,
) : RecordInterceptor<Any, Any> {

    private data class StartState(val startNanos: Long, val requestTime: Instant)

    private val stateHolder = ThreadLocal<StartState>()

    override fun intercept(
        record: ConsumerRecord<Any, Any>,
        consumer: Consumer<Any, Any>,
    ): ConsumerRecord<Any, Any> {
        if (topicMatcher.isExcluded(record.topic())) {
            stateHolder.remove()
            return record
        }
        stateHolder.set(StartState(nanoTimeSupplier(), clock.instant()))
        return record
    }

    override fun success(record: ConsumerRecord<Any, Any>, consumer: Consumer<Any, Any>) {
        val state = consumeStateOrSkip(record.topic()) ?: return
        runCatching { logRecord(record, consumer, state, null) }
    }

    override fun failure(
        record: ConsumerRecord<Any, Any>,
        exception: Exception,
        consumer: Consumer<Any, Any>,
    ) {
        val state = consumeStateOrSkip(record.topic()) ?: return
        runCatching { logRecord(record, consumer, state, exception) }
    }

    override fun afterRecord(record: ConsumerRecord<Any, Any>, consumer: Consumer<Any, Any>) {
        stateHolder.remove()
    }

    override fun clearThreadState(consumer: Consumer<*, *>) {
        stateHolder.remove()
    }

    private fun consumeStateOrSkip(topic: String?): StartState? {
        val existing = stateHolder.get()
        stateHolder.remove()
        if (topicMatcher.isExcluded(topic)) {
            return null
        }
        return existing ?: StartState(nanoTimeSupplier(), clock.instant())
    }

    private fun logRecord(
        record: ConsumerRecord<Any, Any>,
        consumer: Consumer<Any, Any>,
        state: StartState,
        exception: Exception?,
    ) {
        val targetLogger = LoggerFactory.getLogger(target.targetClass)
        if (exception == null && !targetLogger.isInfoEnabled) return
        if (exception != null && !targetLogger.isErrorEnabled) return

        val durationMs = TimeUnit.NANOSECONDS.toMillis((nanoTimeSupplier() - state.startNanos).coerceAtLeast(0L))
        val effectiveEx = unwrapException(exception)
        val group = resolveConsumerGroup(consumer)
        val keyText = record.key()?.toString()?.let { formatter.sanitizeMessage(it) } ?: LogPayloadFormatter.EMPTY_VALUE
        val handlerName = target.resolveHandlerName(record.value())
        val requestTimeText = formatter.formatTime(state.requestTime, clock.zone)

        val parts = mutableListOf(
            "topic=${record.topic()}",
            "partition=${record.partition()}",
            "offset=${record.offset()}",
            "group=$group",
            "key=$keyText",
            "handler=$handlerName",
            "requestTime=$requestTimeText",
            "durationMs=$durationMs",
        )

        if (effectiveEx == null) {
            parts.add("outcome=OK")
        } else {
            parts.add("outcome=ERROR")
            parts.add("exception=${effectiveEx.javaClass.simpleName}")
            parts.add("errorMsg=${formatter.sanitizeMessage(effectiveEx.message)}")
        }

        if (properties.kafka.includePayload) {
            parts.add("payload=${formatter.formatKafkaPayload(record.value())}")
        }

        val message = "KAFKA IN | ${parts.joinToString(" ")}"
        if (effectiveEx == null) {
            targetLogger.info(message)
        } else {
            targetLogger.error(message, effectiveEx)
        }
    }

    private fun resolveConsumerGroup(consumer: Consumer<*, *>): String {
        val fromConsumer = runCatching { consumer.groupMetadata().groupId() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        return fromConsumer ?: containerGroupId?.takeIf { it.isNotBlank() } ?: LogPayloadFormatter.EMPTY_VALUE
    }

    companion object {
        internal fun unwrapException(exception: Throwable?): Throwable? {
            if (exception is ListenerExecutionFailedException) {
                return exception.cause ?: exception
            }
            return exception
        }
    }
}
