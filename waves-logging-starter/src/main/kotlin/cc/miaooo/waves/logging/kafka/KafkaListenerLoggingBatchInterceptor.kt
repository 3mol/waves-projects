package cc.miaooo.waves.logging.kafka

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import cc.miaooo.waves.logging.support.TopicExclusionMatcher
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerRecords
import org.slf4j.LoggerFactory
import org.springframework.kafka.listener.BatchInterceptor
import java.time.Clock
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * 批量 Kafka 消息消费日志拦截器，支持 `@KafkaListener` 批量消费容器。
 */
class KafkaListenerLoggingBatchInterceptor(
    private val target: KafkaListenerTarget,
    private val containerGroupId: String?,
    private val properties: WavesLoggingProperties,
    private val topicMatcher: TopicExclusionMatcher,
    private val formatter: LogPayloadFormatter,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val nanoTimeSupplier: () -> Long = System::nanoTime,
) : BatchInterceptor<Any, Any> {

    private data class StartState(val startNanos: Long, val requestTime: Instant)

    private val stateHolder = ThreadLocal<StartState>()

    override fun intercept(
        records: ConsumerRecords<Any, Any>,
        consumer: Consumer<Any, Any>,
    ): ConsumerRecords<Any, Any> {
        if (areAllTopicsExcluded(records)) {
            stateHolder.remove()
            return records
        }
        stateHolder.set(StartState(nanoTimeSupplier(), clock.instant()))
        return records
    }

    override fun success(records: ConsumerRecords<Any, Any>, consumer: Consumer<Any, Any>) {
        val state = consumeStateOrSkip(records) ?: return
        runCatching { logBatch(records, consumer, state, null) }
    }

    override fun failure(
        records: ConsumerRecords<Any, Any>,
        exception: Exception,
        consumer: Consumer<Any, Any>,
    ) {
        val state = consumeStateOrSkip(records) ?: return
        runCatching { logBatch(records, consumer, state, exception) }
    }

    override fun clearThreadState(consumer: Consumer<*, *>) {
        stateHolder.remove()
    }

    private fun consumeStateOrSkip(records: ConsumerRecords<Any, Any>): StartState? {
        val existing = stateHolder.get()
        stateHolder.remove()
        if (areAllTopicsExcluded(records)) {
            return null
        }
        return existing ?: StartState(nanoTimeSupplier(), clock.instant())
    }

    private fun areAllTopicsExcluded(records: ConsumerRecords<Any, Any>): Boolean {
        val topics = records.partitions().map { it.topic() }.distinct()
        return topics.isNotEmpty() && topics.all { topicMatcher.isExcluded(it) }
    }

    private fun logBatch(
        records: ConsumerRecords<Any, Any>,
        consumer: Consumer<Any, Any>,
        state: StartState,
        exception: Exception?,
    ) {
        val targetLogger = LoggerFactory.getLogger(target.targetClass)
        if (exception == null && !targetLogger.isInfoEnabled) return
        if (exception != null && !targetLogger.isErrorEnabled) return

        val durationMs = TimeUnit.NANOSECONDS.toMillis((nanoTimeSupplier() - state.startNanos).coerceAtLeast(0L))
        val effectiveEx = KafkaListenerLoggingRecordInterceptor.unwrapException(exception)
        val group = runCatching { consumer.groupMetadata().groupId() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: containerGroupId?.takeIf { it.isNotBlank() }
            ?: LogPayloadFormatter.EMPTY_VALUE
        val topics = records.partitions().map { it.topic() }.distinct().joinToString(",")
            .ifEmpty { LogPayloadFormatter.EMPTY_VALUE }
        val handlerName = target.resolveHandlerName(null)
        val requestTimeText = formatter.formatTime(state.requestTime, clock.zone)

        val parts = mutableListOf(
            "topics=$topics",
            "count=${records.count()}",
            "group=$group",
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
            val summary = records.map { rec ->
                mapOf(
                    "topic" to rec.topic(),
                    "partition" to rec.partition(),
                    "offset" to rec.offset(),
                    "key" to rec.key(),
                    "payload" to formatter.toMaskedPayloadNode(rec.value()),
                )
            }
            parts.add("payload=${formatter.formatKafkaPayload(summary)}")
        }

        val message = "KAFKA BATCH IN | ${parts.joinToString(" ")}"
        if (effectiveEx == null) {
            targetLogger.info(message)
        } else {
            targetLogger.error(message, effectiveEx)
        }
    }
}
