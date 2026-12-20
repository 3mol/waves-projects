package cc.miaooo.waves.demo.logging

import cc.miaooo.waves.demo.config.DemoProperties
import com.fasterxml.jackson.databind.ObjectMapper
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class ActionResult {
    SUCCESS,
    BIZ_ERROR,
    HTTP_ERROR,
    TIMEOUT,
    SKIPPED,
    INJECTED,
}

data class ActionLogEntry(
    val event: String = "ACTION",
    val timestamp: String = Instant.now().toString(),
    val runId: String,
    val scenario: String,
    val role: String,
    val actor: String,
    val worker: String,
    val action: String,
    val docType: String,
    val docCode: String,
    val refCodes: Map<String, String> = emptyMap(),
    val fromStatus: String? = null,
    val toStatus: String? = null,
    val waitMs: Long = 0L,
    val thinkMs: Long = 0L,
    val apiMs: Long = 0L,
    val result: ActionResult,
    val httpStatus: Int? = null,
    val errorCode: Int? = null,
    val errorMsg: String? = null,
    val traceId: String? = null,
)

@Component
class ActionRingBuffer(
    props: DemoProperties,
) {
    private val maxSize = props.ringBufferSize.coerceAtLeast(100)
    private val buffer = ArrayDeque<ActionLogEntry>(maxSize)

    @Synchronized
    fun append(entry: ActionLogEntry) {
        if (buffer.size >= maxSize) {
            buffer.removeFirst()
        }
        buffer.addLast(entry)
    }

    @Synchronized
    fun listByRole(role: String, limit: Int = 50): List<ActionLogEntry> {
        val capped = limit.coerceIn(1, 500)
        return buffer.asSequence()
            .filter { it.role == role }
            .toList()
            .asReversed()
            .take(capped)
    }

    @Synchronized
    fun recent(limit: Int = 50): List<ActionLogEntry> {
        val capped = limit.coerceIn(1, 500)
        return buffer.toList().asReversed().take(capped)
    }

    @Synchronized
    fun size(): Int = buffer.size
}

@Component
class DemoMetrics(
    private val meterRegistry: MeterRegistry,
) {
    private val backlogs = ConcurrentHashMap<String, AtomicLong>()
    private val dltOpenGauge = AtomicLong(0L)
    private val outboxDeadGauge = AtomicLong(0L)

    init {
        meterRegistry.gauge("demo_dlt_open_total", dltOpenGauge)
        meterRegistry.gauge("demo_outbox_dead_total", outboxDeadGauge)
    }

    fun recordAction(role: String, result: ActionResult, code: Int?, thinkMs: Long, apiMs: Long) {
        val codeTag = code?.toString() ?: "none"
        meterRegistry.counter(
            "demo_action_total",
            "role", role,
            "result", result.name,
            "code", codeTag,
        ).increment()
        Timer.builder("demo_stage_duration_seconds")
            .tag("stage", role)
            .tag("kind", "human")
            .register(meterRegistry)
            .record(thinkMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        Timer.builder("demo_stage_duration_seconds")
            .tag("stage", role)
            .tag("kind", "api")
            .register(meterRegistry)
            .record(apiMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
    }

    fun setBacklog(role: String, value: Long) {
        val holder = backlogs.computeIfAbsent(role) { key ->
            AtomicLong(0L).also { ref ->
                meterRegistry.gauge("demo_backlog", listOf(io.micrometer.core.instrument.Tag.of("role", key)), ref)
            }
        }
        holder.set(value.coerceAtLeast(0L))
    }

    fun recordStuck(stage: String) {
        meterRegistry.counter("demo_stuck_total", "stage", stage).increment()
    }

    fun recordInvariantViolation(rule: String) {
        meterRegistry.counter("demo_invariant_violation_total", "rule", rule).increment()
    }

    fun setOpsCounts(dltOpen: Long, outboxDead: Long) {
        dltOpenGauge.set(dltOpen.coerceAtLeast(0L))
        outboxDeadGauge.set(outboxDead.coerceAtLeast(0L))
    }
}

@Component
class DemoEventLogger(
    private val ringBuffer: ActionRingBuffer,
    private val metrics: DemoMetrics,
    private val objectMapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun recordAction(entry: ActionLogEntry) {
        ringBuffer.append(entry)
        metrics.recordAction(entry.role, entry.result, entry.errorCode, entry.thinkMs, entry.apiMs)
        val json = runCatching { objectMapper.writeValueAsString(entry) }.getOrDefault(entry.toString())
        if (entry.result == ActionResult.SUCCESS || entry.result == ActionResult.SKIPPED) {
            log.info(json)
        } else {
            log.warn(json)
        }
    }

    fun heartbeat(
        runId: String,
        scenario: String,
        role: String,
        activeWorkers: Int,
        backlog: Long,
        completed: Long,
        failed: Long,
    ) {
        val payload = mapOf(
            "event" to "HEARTBEAT",
            "timestamp" to Instant.now().toString(),
            "runId" to runId,
            "scenario" to scenario,
            "role" to role,
            "activeWorkers" to activeWorkers,
            "backlog" to backlog,
            "completed" to completed,
            "failed" to failed,
        )
        log.info(runCatching { objectMapper.writeValueAsString(payload) }.getOrDefault(payload.toString()))
    }

    fun control(message: String, details: Map<String, Any?> = emptyMap()) {
        val payload = LinkedHashMap<String, Any?>().apply {
            put("event", "CONTROL")
            put("timestamp", Instant.now().toString())
            put("message", message)
            putAll(details)
        }
        log.info(runCatching { objectMapper.writeValueAsString(payload) }.getOrDefault(payload.toString()))
    }

    fun stuck(docType: String, docCode: String, stage: String, stuckSeconds: Long, traceId: String?) {
        val payload = linkedMapOf<String, Any?>(
            "event" to "STUCK",
            "timestamp" to Instant.now().toString(),
            "docType" to docType,
            "docCode" to docCode,
            "stage" to stage,
            "stuckSeconds" to stuckSeconds,
            "traceId" to traceId,
        )
        log.warn(runCatching { objectMapper.writeValueAsString(payload) }.getOrDefault(payload.toString()))
    }

    fun invariantViolation(rule: String, message: String, details: Map<String, Any?> = emptyMap()) {
        val payload = linkedMapOf<String, Any?>(
            "event" to "INVARIANT",
            "timestamp" to Instant.now().toString(),
            "rule" to rule,
            "message" to message,
            "details" to details,
        )
        log.error(runCatching { objectMapper.writeValueAsString(payload) }.getOrDefault(payload.toString()))
    }
}
