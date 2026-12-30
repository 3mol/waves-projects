package cc.miaooo.waves.eventing.dlt

import cc.miaooo.waves.eventing.outbox.OutboxRelay
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import com.fasterxml.jackson.databind.ObjectMapper
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.support.JacksonUtils
import org.springframework.kafka.support.KafkaHeaders
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * 死信归档消费监听器：
 *
 * - 使用原始字节 (`ByteArray`) 接收 DLT 消息，避免无法反序列化的毒丸消息二次触发反序列化异常；
 * - 依据 `kafka_dlt-original-consumer-group` 过滤非本消费组产生的共享 Topic 死信（例如 `ShipmentCompleted-dlt`）；
 * - 通过 `(original_topic, original_partition, original_offset, consumer_group)` 唯一约束幂等落库。
 */
class DltArchiveListener(
    private val store: DltArchiveStore,
    private val serviceConsumerGroup: String,
    private val objectMapper: ObjectMapper = JacksonUtils.enhancedObjectMapper(),
    private val allowedConsumerGroups: Set<String> = emptySet(),
) {

    private val log = LoggerFactory.getLogger(javaClass)

    private val effectiveAllowedGroups: Set<String> = allowedConsumerGroups
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()
        .ifEmpty {
            serviceConsumerGroup.trim().takeIf { it.isNotEmpty() }?.let(::setOf) ?: emptySet()
        }

    fun onDltRecord(record: ConsumerRecord<String, ByteArray>) {
        val headerGroup = headerString(record, KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP)?.trim()
        if (!headerGroup.isNullOrBlank() &&
            effectiveAllowedGroups.isNotEmpty() &&
            headerGroup !in effectiveAllowedGroups
        ) {
            log.debug(
                "跳过其他消费组的 DLT 消息: dltTopic={}, headerGroup={}, allowedGroups={}",
                record.topic(), headerGroup, effectiveAllowedGroups,
            )
            return
        }

        val originalTopic = headerString(record, KafkaHeaders.DLT_ORIGINAL_TOPIC)
            ?.takeIf { it.isNotBlank() }
            ?: stripDltSuffix(record.topic())
        val originalPartition = parseIntHeader(record, KafkaHeaders.DLT_ORIGINAL_PARTITION) ?: record.partition()
        val originalOffset = parseLongHeader(record, KafkaHeaders.DLT_ORIGINAL_OFFSET) ?: record.offset()
        val effectiveGroup = headerGroup?.takeIf { it.isNotBlank() }
            ?: serviceConsumerGroup.ifBlank { "unknown" }

        val payloadJson = record.value()?.toString(StandardCharsets.UTF_8) ?: ""
        val eventId = headerString(record, OutboxRelay.EVENT_ID_HEADER)
            ?.takeIf { it.isNotBlank() }
            ?: extractEventIdFromJson(payloadJson)

        val event = NewDeadLetterEvent(
            originalTopic = originalTopic,
            originalPartition = originalPartition,
            originalOffset = originalOffset,
            dltTopic = record.topic(),
            consumerGroup = effectiveGroup,
            eventId = eventId,
            eventKey = record.key(),
            eventType = headerString(record, OutboxRelay.TYPE_ID_HEADER)?.takeIf { it.isNotBlank() },
            payloadJson = payloadJson,
            traceparent = headerString(record, TraceContextCodec.TRACEPARENT_HEADER)?.takeIf { it.isNotBlank() },
            exceptionClass = (headerString(record, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN)
                ?: headerString(record, KafkaHeaders.DLT_EXCEPTION_FQCN))
                ?.takeIf { it.isNotBlank() },
            exceptionMessage = headerString(record, KafkaHeaders.DLT_EXCEPTION_MESSAGE),
            stacktrace = headerString(record, KafkaHeaders.DLT_EXCEPTION_STACKTRACE),
        )

        val insertedId = store.insertIgnoreDuplicate(event)
        if (insertedId != null) {
            log.warn(
                "已归档 DLT 死信记录: id={}, originalTopic={}, partition={}, offset={}, group={}, eventId={}",
                insertedId, originalTopic, originalPartition, originalOffset, effectiveGroup, eventId,
            )
        } else {
            log.debug(
                "忽略重复 DLT 死信记录: originalTopic={}, partition={}, offset={}, group={}",
                originalTopic, originalPartition, originalOffset, effectiveGroup,
            )
        }
    }

    private fun extractEventIdFromJson(payloadJson: String): String? =
        runCatching {
            val node = objectMapper.readTree(payloadJson)
            node?.get("eventId")?.takeIf { it.isTextual }?.asText()?.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun headerString(record: ConsumerRecord<*, *>, key: String): String? =
        record.headers().lastHeader(key)?.value()?.toString(StandardCharsets.UTF_8)

    private fun parseIntHeader(record: ConsumerRecord<*, *>, key: String): Int? {
        val bytes = record.headers().lastHeader(key)?.value() ?: return null
        return if (bytes.size == Int.SIZE_BYTES) {
            ByteBuffer.wrap(bytes).int
        } else {
            bytes.toString(StandardCharsets.UTF_8).trim().toIntOrNull()
        }
    }

    private fun parseLongHeader(record: ConsumerRecord<*, *>, key: String): Long? {
        val bytes = record.headers().lastHeader(key)?.value() ?: return null
        return if (bytes.size == Long.SIZE_BYTES) {
            ByteBuffer.wrap(bytes).long
        } else {
            bytes.toString(StandardCharsets.UTF_8).trim().toLongOrNull()
        }
    }

    companion object {
        fun stripDltSuffix(topic: String): String = when {
            topic.endsWith("-dlt", ignoreCase = true) -> topic.dropLast(4)
            topic.endsWith(".DLT", ignoreCase = true) -> topic.dropLast(4)
            else -> topic
        }
    }
}
