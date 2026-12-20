package cc.miaooo.waves.demo.tracker

import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.logging.ActionLogEntry
import cc.miaooo.waves.demo.logging.ActionResult
import cc.miaooo.waves.demo.logging.DemoEventLogger
import cc.miaooo.waves.demo.logging.DemoMetrics
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.LinkedHashMap

data class TimelineStage(
    val timestamp: String,
    val stage: String,
    val kind: String,
    val role: String,
    val actor: String,
    val worker: String = "",
    val action: String,
    val thinkMs: Long = 0L,
    val apiMs: Long = 0L,
    val durationMs: Long,
    val result: String,
    val errorCode: Int? = null,
    val errorMsg: String? = null,
    val traceId: String? = null,
)

data class DocumentTimeline(
    val docCode: String,
    val docType: String,
    val refCodes: Map<String, String>,
    val stages: List<TimelineStage>,
    val currentStatus: String,
    val stuck: Boolean,
    val lastUpdatedAt: String,
)

data class StuckDocumentDto(
    val docCode: String,
    val docType: String,
    val currentStatus: String,
    val expectedNextStage: String,
    val stuckSeconds: Long,
    val lastTraceId: String?,
)

private class MutableTimeline(
    val docCode: String,
    var docType: String,
    val refCodes: LinkedHashMap<String, String> = LinkedHashMap(),
    val stages: MutableList<TimelineStage> = mutableListOf(),
    var currentStatus: String = "UNKNOWN",
    var stuck: Boolean = false,
    var lastUpdatedAt: Instant = Instant.now(),
    var lastTraceId: String? = null,
    var alertedStatus: String? = null,
) {
    fun toDto(): DocumentTimeline = DocumentTimeline(
        docCode = docCode,
        docType = docType,
        refCodes = refCodes.toMap(),
        stages = stages.toList(),
        currentStatus = currentStatus,
        stuck = stuck,
        lastUpdatedAt = lastUpdatedAt.toString(),
    )
}

/**
 * 单据时间线追踪与卡点检测器：
 * - 按 docCode 记录每次动作的阶段、耗时、角色与 traceId；
 * - 为 refCodes 建立索引，按关联单据编码也可查询；
 * - 非终态超过 stageSlaSeconds 未推进即判定为 STUCK（同单同状态仅告警一次）。
 */
@Component
class DocumentTracker(
    private val props: DemoProperties,
    private val eventLogger: DemoEventLogger,
    private val metrics: DemoMetrics,
) {
    private val terminalStatuses = setOf(
        "COMPLETED",
        "CANCELLED",
        "CLOSED",
        "FULLY_RECEIVED",
        "EXCEPTION",
        "FINISHED",
        "SUCCESS",
        "FAILED",
        "HANDED_OVER",
    )

    private val maxTracked = props.maxTrackedDocs.coerceAtLeast(100)

    private val timelines = object : LinkedHashMap<String, MutableTimeline>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableTimeline>?): Boolean =
            size > maxTracked
    }

    private val refIndex = LinkedHashMap<String, String>()

    @Synchronized
    fun recordAction(entry: ActionLogEntry, now: Instant = Instant.now()) {
        val t = timelines.computeIfAbsent(entry.docCode) {
            MutableTimeline(docCode = entry.docCode, docType = entry.docType, lastUpdatedAt = now)
        }
        t.docType = entry.docType
        entry.refCodes.forEach { (k, v) ->
            if (v.isNotBlank()) {
                t.refCodes[k] = v
                refIndex[v] = entry.docCode
            }
        }
        if (entry.result == ActionResult.SUCCESS || entry.result == ActionResult.INJECTED) {
            val status = entry.toStatus ?: t.currentStatus
            if (status != t.currentStatus) {
                t.stuck = false
                t.alertedStatus = null
            }
            t.currentStatus = status
        }
        t.lastUpdatedAt = now
        if (!entry.traceId.isNullOrBlank()) {
            t.lastTraceId = entry.traceId
        }
        t.stages.add(
            TimelineStage(
                timestamp = entry.timestamp,
                stage = entry.toStatus ?: entry.fromStatus ?: "UNKNOWN",
                kind = "human",
                role = entry.role,
                actor = entry.actor,
                worker = entry.worker,
                action = entry.action,
                thinkMs = entry.thinkMs,
                apiMs = entry.apiMs,
                durationMs = (entry.thinkMs + entry.apiMs).coerceAtLeast(0L),
                result = entry.result.name,
                errorCode = entry.errorCode,
                errorMsg = entry.errorMsg,
                traceId = entry.traceId,
            ),
        )
        if (t.stages.size > 100) {
            t.stages.removeAt(0)
        }
    }

    @Synchronized
    fun getTimeline(code: String): DocumentTimeline? {
        val direct = timelines[code]
        if (direct != null) return direct.toDto()
        val mapped = refIndex[code] ?: return null
        return timelines[mapped]?.toDto()
    }

    @Synchronized
    fun detectStuck(now: Instant = Instant.now()): List<StuckDocumentDto> {
        val slaSeconds = props.stageSlaSeconds.coerceAtLeast(1L)
        val stuckList = mutableListOf<StuckDocumentDto>()
        timelines.values.forEach { t ->
            if (t.currentStatus in terminalStatuses) {
                t.stuck = false
                return@forEach
            }
            val elapsed = Duration.between(t.lastUpdatedAt, now).seconds.coerceAtLeast(0L)
            if (elapsed >= slaSeconds) {
                t.stuck = true
                val expectedNext = "${t.docType}:${t.currentStatus}->next"
                stuckList.add(
                    StuckDocumentDto(
                        docCode = t.docCode,
                        docType = t.docType,
                        currentStatus = t.currentStatus,
                        expectedNextStage = expectedNext,
                        stuckSeconds = elapsed,
                        lastTraceId = t.lastTraceId,
                    ),
                )
                if (t.alertedStatus != t.currentStatus) {
                    t.alertedStatus = t.currentStatus
                    metrics.recordStuck("${t.docType}:${t.currentStatus}")
                    eventLogger.stuck(t.docType, t.docCode, "${t.docType}:${t.currentStatus}", elapsed, t.lastTraceId)
                }
            }
        }
        return stuckList.sortedByDescending { it.stuckSeconds }
    }

    @Synchronized
    fun clear() {
        timelines.clear()
        refIndex.clear()
    }
}
