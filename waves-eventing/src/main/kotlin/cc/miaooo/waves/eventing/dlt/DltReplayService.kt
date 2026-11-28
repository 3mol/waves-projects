package cc.miaooo.waves.eventing.dlt

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.eventing.kafka.RawJsonKafkaSender
import cc.miaooo.waves.eventing.outbox.OutboxRelay
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory

/**
 * 死信人工重放与忽略服务：
 *
 * - 重放时仅保留业务头（`__TypeId__`、`waves_event_id`、`traceparent` 与 `waves_dlt_replayed_id`），
 *   彻底剥离所有 `kafka_dlt-*` 历史异常头，防止二次进 DLT 时头信息污染；
 * - 继承原事件 `traceparent` 派生子 Span，串联原链路与重放消费链路；
 * - 已 `IGNORED` 记录禁止重放。
 */
class DltReplayService(
    private val store: DltArchiveStore,
    private val rawSender: RawJsonKafkaSender,
    private val traceContextCodec: TraceContextCodec,
    private val timeoutMs: Long = 10_000L,
    private val meterRegistry: MeterRegistry? = null,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun replay(id: Long): DeadLetterRecord {
        val record = store.findById(id)
            ?: throw BusinessException(404, "死信记录不存在: $id")
        if (record.status == DltStatus.IGNORED) {
            throw BusinessException(400, "死信记录已忽略，不可重放: $id")
        }

        traceContextCodec.runWithExtractedParent(
            traceparent = record.traceparent,
            spanName = "dlt.replay ${record.originalTopic}",
        ) { childTraceparent ->
            rawSender.sendSync(
                topic = record.originalTopic,
                key = record.eventKey,
                payloadJson = record.payloadJson,
                headers = mapOf(
                    OutboxRelay.TYPE_ID_HEADER to record.eventType,
                    OutboxRelay.EVENT_ID_HEADER to record.eventId,
                    TraceContextCodec.TRACEPARENT_HEADER to childTraceparent,
                    REPLAYED_ID_HEADER to record.id.toString(),
                ),
                timeoutMs = timeoutMs,
            )
        }

        val updated = store.markReplayed(id) ?: record
        meterRegistry?.counter("waves.event.dlt.replayed", "topic", record.originalTopic)?.increment()
        log.info(
            "死信记录已重放回原 Topic: id={}, originalTopic={}, key={}, replayCount={}",
            record.id, record.originalTopic, record.eventKey, updated.replayCount,
        )
        return updated
    }

    fun replayBatch(ids: List<Long>): DltReplayBatchResult {
        val distinctIds = ids.distinct()
        var succeeded = 0
        val failures = mutableListOf<DltReplayFailure>()
        for (id in distinctIds) {
            try {
                replay(id)
                succeeded++
            } catch (ex: Exception) {
                failures.add(DltReplayFailure(id = id, reason = ex.message ?: ex.javaClass.simpleName))
            }
        }
        return DltReplayBatchResult(
            requested = distinctIds.size,
            succeeded = succeeded,
            failed = failures.size,
            failures = failures,
        )
    }

    fun ignore(id: Long, note: String?): DeadLetterRecord {
        val existing = store.findById(id)
            ?: throw BusinessException(404, "死信记录不存在: $id")
        val updated = store.markIgnored(id, note) ?: existing
        log.info("死信记录已标记为 IGNORED: id={}, originalTopic={}, note={}", id, existing.originalTopic, note)
        return updated
    }

    companion object {
        const val REPLAYED_ID_HEADER = "waves_dlt_replayed_id"
    }
}
