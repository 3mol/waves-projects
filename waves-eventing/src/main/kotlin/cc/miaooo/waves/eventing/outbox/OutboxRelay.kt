package cc.miaooo.waves.eventing.outbox

import cc.miaooo.waves.eventing.kafka.RawJsonKafkaSender
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import io.micrometer.core.instrument.Timer
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Outbox 后台投递与清理执行器。
 *
 * - 支持 `afterCommit` 防抖即时唤醒与固定间隔轮询兜底；
 * - 同一 `event_key` 在批内严格保序（前一条失败则跳过本批后续同 key 记录，配合 SQL 级 FIFO 守卫）；
 * - 发送失败按指数退避（上限 60s）重试，超过 `maxRetries` 置为 `DEAD`。
 */
class OutboxRelay(
    private val outboxStore: OutboxStore,
    private val rawSender: RawJsonKafkaSender,
    private val transactionManager: PlatformTransactionManager,
    private val traceContextCodec: TraceContextCodec,
    private val properties: OutboxProperties,
    private val meterRegistry: MeterRegistry? = null,
) : SmartLifecycle {

    private val log = LoggerFactory.getLogger(javaClass)
    private val txTemplate = TransactionTemplate(transactionManager)
    private val running = AtomicBoolean(false)
    private val dispatchQueued = AtomicBoolean(false)

    @Volatile
    private var scheduler: ScheduledExecutorService? = null

    fun signalDispatch() {
        val exec = scheduler ?: return
        if (!running.get() || exec.isShutdown) return
        if (dispatchQueued.compareAndSet(false, true)) {
            runCatching {
                exec.execute {
                    dispatchQueued.set(false)
                    drainPending()
                }
            }.onFailure {
                dispatchQueued.set(false)
            }
        }
    }

    fun drainPending() {
        var batches = 0
        while (batches < MAX_BATCHES_PER_DRAIN) {
            val hasMore = dispatchNextBatch()
            batches++
            if (!hasMore) break
        }
    }

    /**
     * 执行单批锁定、发送与状态更新。
     * 返回 true 表示本次拉满 `batchSize` 且存在后续立即续拉的可能。
     */
    fun dispatchNextBatch(): Boolean {
        val result = txTemplate.execute {
            val batch = outboxStore.claimPendingBatch(properties.batchSize, Instant.now())
            if (batch.isEmpty()) {
                return@execute false
            }
            val failedKeys = HashSet<String>()
            var sentAny = false

            for (record in batch) {
                if (record.eventKey.isNotEmpty() && record.eventKey in failedKeys) {
                    continue
                }
                val startNanos = System.nanoTime()
                var outcome = "success"
                try {
                    traceContextCodec.runWithExtractedParent(
                        traceparent = record.traceparent,
                        spanName = "outbox.dispatch ${record.topic}",
                    ) { childTraceparent ->
                        rawSender.sendSync(
                            topic = record.topic,
                            key = record.eventKey,
                            payloadJson = record.payloadJson,
                            headers = mapOf(
                                TYPE_ID_HEADER to record.eventType,
                                EVENT_ID_HEADER to record.eventId,
                                TraceContextCodec.TRACEPARENT_HEADER to childTraceparent,
                            ),
                            timeoutMs = properties.sendTimeoutMs,
                        )
                    }
                    outboxStore.markSent(record.id, Instant.now())
                    sentAny = true
                } catch (ex: Exception) {
                    val nextRetryCount = record.retryCount + 1
                    val isDead = nextRetryCount >= properties.maxRetries
                    outcome = if (isDead) "dead" else "retry"
                    val backoffSeconds = (1L shl record.retryCount.coerceAtMost(10)).coerceAtMost(60L)
                    val nextRetryAt = Instant.now().plusSeconds(backoffSeconds)
                    val errMsg = "${ex.javaClass.simpleName}: ${ex.message ?: "send failed"}"
                    outboxStore.markRetryOrDead(record.id, nextRetryCount, properties.maxRetries, nextRetryAt, errMsg)
                    if (record.eventKey.isNotEmpty()) {
                        failedKeys.add(record.eventKey)
                    }
                    if (isDead) {
                        log.error(
                            "Outbox 事件达到最大重试次数已置 DEAD: id={}, topic={}, key={}, eventId={}",
                            record.id, record.topic, record.eventKey, record.eventId, ex,
                        )
                    } else {
                        log.warn(
                            "Outbox 事件发送失败，将在 {}s 后重试 ({}/{}): id={}, topic={}, key={}",
                            backoffSeconds, nextRetryCount, properties.maxRetries, record.id, record.topic, record.eventKey, ex,
                        )
                    }
                } finally {
                    val tags = Tags.of("topic", record.topic, "outcome", outcome)
                    meterRegistry?.counter("waves.outbox.dispatch", tags)?.increment()
                    meterRegistry?.let { reg ->
                        Timer.builder("waves.outbox.dispatch.duration")
                            .tags(tags)
                            .register(reg)
                            .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS)
                    }
                }
            }

            batch.size >= properties.batchSize && sentAny && failedKeys.isEmpty()
        }
        return result == true
    }

    fun cleanupSent(): Int {
        val cutoff = Instant.now().minus(properties.retentionDays.coerceAtLeast(1L), ChronoUnit.DAYS)
        val deleted = txTemplate.execute { outboxStore.deleteSentOlderThan(cutoff) } ?: 0
        if (deleted > 0) {
            log.info("清理已完成 Outbox 历史记录: deleted={}", deleted)
        }
        return deleted
    }

    override fun start() {
        if (!running.compareAndSet(false, true)) return
        val exec = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "waves-outbox-relay").apply { isDaemon = true }
        }
        scheduler = exec
        val pollMs = properties.pollIntervalMs.coerceAtLeast(100L)
        exec.scheduleWithFixedDelay(
            {
                if (running.get()) {
                    runCatching { drainPending() }
                        .onFailure { log.error("Outbox 轮询异常", it) }
                }
            },
            pollMs,
            pollMs,
            TimeUnit.MILLISECONDS,
        )
        val cleanupMs = properties.cleanupIntervalMs.coerceAtLeast(60_000L)
        exec.scheduleWithFixedDelay(
            {
                if (running.get()) {
                    runCatching { cleanupSent() }
                        .onFailure { log.warn("Outbox 历史清理异常", it) }
                }
            },
            cleanupMs,
            cleanupMs,
            TimeUnit.MILLISECONDS,
        )
    }

    override fun stop() {
        if (!running.compareAndSet(true, false)) return
        scheduler?.shutdownNow()
        scheduler = null
    }

    override fun isRunning(): Boolean = running.get()

    override fun isAutoStartup(): Boolean = true

    override fun getPhase(): Int = Int.MAX_VALUE - 1000

    companion object {
        const val TYPE_ID_HEADER = "__TypeId__"
        const val EVENT_ID_HEADER = "waves_event_id"
        private const val MAX_BATCHES_PER_DRAIN = 20
    }
}
