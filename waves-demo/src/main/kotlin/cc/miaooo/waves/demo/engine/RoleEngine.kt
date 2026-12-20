package cc.miaooo.waves.demo.engine

import cc.miaooo.waves.demo.client.DemoApiException
import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoConfigManager
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.RoleConfig
import cc.miaooo.waves.demo.logging.ActionLogEntry
import cc.miaooo.waves.demo.logging.ActionResult
import cc.miaooo.waves.demo.logging.DemoEventLogger
import cc.miaooo.waves.demo.logging.DemoMetrics
import cc.miaooo.waves.demo.roles.PendingTask
import cc.miaooo.waves.demo.roles.RoleHandler
import cc.miaooo.waves.demo.tracker.DocumentTracker
import cc.miaooo.waves.demo.tracker.InvariantChecker
import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class DemoRunState {
    RUNNING,
    PAUSED,
}

data class RoleRuntimeStats(
    val role: String,
    val displayName: String,
    val actor: String,
    val enabled: Boolean,
    val inShift: Boolean,
    val capacity: Int,
    val activeWorkers: Int,
    val backlog: Long,
    val completed: Long,
    val failed: Long,
    val successRate: Double,
    val avgThinkMs: Double,
    val avgApiMs: Double,
)

private class RoleStateTracker(val role: String) {
    val activeWorkers = AtomicInteger(0)
    val backlog = AtomicLong(0L)
    val completed = AtomicLong(0L)
    val failed = AtomicLong(0L)
    val totalThinkMs = AtomicLong(0L)
    val totalApiMs = AtomicLong(0L)
    val totalActions = AtomicLong(0L)
    val queue = LinkedBlockingDeque<PendingTask>()
    val firstSeenAt = ConcurrentHashMap<String, Instant>()
}

/**
 * 演示角色引擎：按每个角色独立轮询待办队列、按 capacity 弹性调度工人、
 * 执行人工耗时模拟 + 本地领取锁 + 结构化日志 + 心跳汇总。
 */
@Component
class RoleEngine(
    private val props: DemoProperties,
    private val configManager: DemoConfigManager,
    handlers: List<RoleHandler>,
    private val http: RoleHttpClient,
    private val claimRegistry: InFlightClaimRegistry,
    private val thinkTimeSampler: ThinkTimeSampler,
    private val eventLogger: DemoEventLogger,
    private val metrics: DemoMetrics,
    private val documentTracker: DocumentTracker,
    private val invariantChecker: InvariantChecker,
) {
    private val handlerMap = handlers.associateBy { it.role }
    private val trackers = ConcurrentHashMap<String, RoleStateTracker>()

    private val running = AtomicBoolean(false)
    private val startedAtRef = AtomicLong(0L)

    @Volatile
    private var currentRunId: String = newRunId()

    val runId: String get() = currentRunId

    private val scheduler: ScheduledExecutorService = Executors.newScheduledThreadPool(2)
    private val workerPool: ExecutorService = Executors.newCachedThreadPool()
    private val pollerStarted = AtomicBoolean(false)

    init {
        handlerMap.keys.forEach { trackers[it] = RoleStateTracker(it) }
    }

    fun isRunning(): Boolean = running.get()

    fun state(): DemoRunState = if (running.get()) DemoRunState.RUNNING else DemoRunState.PAUSED

    fun uptimeSeconds(): Long {
        val started = startedAtRef.get()
        return if (started == 0L || !running.get()) 0L else (System.currentTimeMillis() - started) / 1000L
    }

    @Synchronized
    fun start() {
        if (running.get()) return
        running.set(true)
        if (startedAtRef.get() == 0L) {
            startedAtRef.set(System.currentTimeMillis())
        }
        runCatching {
            http.postJson("control", props.adminUsername, runId, "/api/sync/mock/start")
        }.onFailure {
            eventLogger.control("mock sync start skipped/failed: ${it.message}", mapOf("runId" to runId))
        }
        eventLogger.control("demo engine started", mapOf("runId" to runId, "scenario" to configManager.currentScenario()))
        ensureLoopsStarted()
    }

    @Synchronized
    fun pause() {
        if (!running.get()) return
        running.set(false)
        runCatching {
            http.postJson("control", props.adminUsername, runId, "/api/sync/mock/pause")
        }.onFailure {
            eventLogger.control("mock sync pause skipped/failed: ${it.message}", mapOf("runId" to runId))
        }
        eventLogger.control("demo engine paused", mapOf("runId" to runId, "scenario" to configManager.currentScenario()))
    }

    fun roleStats(): List<RoleRuntimeStats> = configManager.snapshot().roles.map { cfg ->
        val t = trackers.computeIfAbsent(cfg.role) { RoleStateTracker(it) }
        val completed = t.completed.get()
        val failed = t.failed.get()
        val total = t.totalActions.get()
        RoleRuntimeStats(
            role = cfg.role,
            displayName = cfg.displayName,
            actor = cfg.actor,
            enabled = cfg.enabled,
            inShift = isInShift(cfg),
            capacity = cfg.capacity,
            activeWorkers = t.activeWorkers.get(),
            backlog = t.backlog.get(),
            completed = completed,
            failed = failed,
            successRate = if (total == 0L) 1.0 else completed.toDouble() / total.toDouble(),
            avgThinkMs = if (total == 0L) 0.0 else t.totalThinkMs.get().toDouble() / total.toDouble(),
            avgApiMs = if (total == 0L) 0.0 else t.totalApiMs.get().toDouble() / total.toDouble(),
        )
    }

    private fun ensureLoopsStarted() {
        if (!pollerStarted.compareAndSet(false, true)) return
        handlerMap.values.forEach { handler ->
            scheduleNextPoll(handler, delayMs = 200L)
        }
        scheduler.scheduleAtFixedRate(
            { emitHeartbeats() },
            props.heartbeatIntervalMs.coerceAtLeast(10_000L),
            props.heartbeatIntervalMs.coerceAtLeast(10_000L),
            TimeUnit.MILLISECONDS,
        )
        scheduler.scheduleAtFixedRate(
            {
                if (running.get()) {
                    runCatching { documentTracker.detectStuck() }
                    runCatching { invariantChecker.runOnce(runId) }
                }
            },
            props.invariantCheckIntervalMs.coerceAtLeast(10_000L),
            props.invariantCheckIntervalMs.coerceAtLeast(10_000L),
            TimeUnit.MILLISECONDS,
        )
    }

    private fun scheduleNextPoll(handler: RoleHandler, delayMs: Long) {
        scheduler.schedule(
            {
                try {
                    pollAndDispatch(handler)
                } catch (ex: Throwable) {
                    eventLogger.control(
                        "role poll loop error role=${handler.role}: ${ex.message}",
                        mapOf("role" to handler.role, "runId" to runId),
                    )
                } finally {
                    val cfg = configManager.roleConfig(handler.role)
                    val timeScale = configManager.globalConfig().timeScale
                    val nextDelay = (cfg.pollIntervalMs * timeScale).toLong().coerceAtLeast(250L)
                    if (!scheduler.isShutdown) {
                        scheduleNextPoll(handler, nextDelay)
                    }
                }
            },
            delayMs.coerceAtLeast(50L),
            TimeUnit.MILLISECONDS,
        )
    }

    private fun pollAndDispatch(handler: RoleHandler) {
        if (!running.get()) return
        val cfg = configManager.roleConfig(handler.role)
        val tracker = trackers.computeIfAbsent(cfg.role) { RoleStateTracker(it) }
        if (!cfg.enabled || cfg.capacity <= 0 || !isInShift(cfg)) {
            return
        }
        val pollResult = handler.poll(cfg, runId, http)
        tracker.backlog.set(pollResult.backlog)
        metrics.setBacklog(cfg.role, pollResult.backlog)

        val now = Instant.now()
        pollResult.tasks.forEach { task ->
            val key = claimRegistry.key(task.docType, task.docCode)
            tracker.firstSeenAt.putIfAbsent(key, now)
            if (cfg.claimEnabled) {
                if (!claimRegistry.tryClaim(task.docType, task.docCode, now)) {
                    return@forEach
                }
            } else if (claimRegistry.isBackedOff(task.docType, task.docCode, now)) {
                return@forEach
            }
            tracker.queue.offerLast(task)
        }

        // 按 capacity 动态补齐工人线程
        while (tracker.activeWorkers.get() < cfg.capacity && tracker.queue.isNotEmpty()) {
            val workerIdx = tracker.activeWorkers.incrementAndGet()
            val workerName = "${cfg.role}-$workerIdx"
            workerPool.submit { runWorker(handler, tracker, workerName) }
        }
    }

    private fun runWorker(handler: RoleHandler, tracker: RoleStateTracker, workerName: String) {
        try {
            while (running.get()) {
                val cfg = configManager.roleConfig(handler.role)
                if (!cfg.enabled || !isInShift(cfg) || tracker.activeWorkers.get() > cfg.capacity) {
                    break
                }
                val task = tracker.queue.pollFirst() ?: break
                executeOneTask(handler, tracker, cfg, workerName, task)
            }
        } finally {
            tracker.activeWorkers.decrementAndGet()
        }
    }

    private fun executeOneTask(
        handler: RoleHandler,
        tracker: RoleStateTracker,
        cfg: RoleConfig,
        workerName: String,
        task: PendingTask,
    ) {
        val key = claimRegistry.key(task.docType, task.docCode)
        val firstSeen = tracker.firstSeenAt.remove(key) ?: Instant.now()
        val waitMs = (System.currentTimeMillis() - firstSeen.toEpochMilli()).coerceAtLeast(0L)
        val thinkMs = thinkTimeSampler.sampleMs(cfg.thinkTime, configManager.globalConfig().timeScale)

        if (thinkMs > 0L) {
            runCatching { Thread.sleep(thinkMs) }
        }

        val apiStart = System.currentTimeMillis()
        var result = ActionResult.SUCCESS
        var httpStatus = 200
        var errorCode: Int? = null
        var errorMsg: String? = null
        var traceId: String? = null
        var actualToStatus = task.toStatus

        try {
            val nextStatus = handler.execute(task, cfg, runId, http)
            if (!nextStatus.isNullOrBlank()) {
                actualToStatus = nextStatus
            }
            if (task.action.endsWith(".exception")) {
                result = ActionResult.INJECTED
            }
            claimRegistry.recordSuccess(task.docType, task.docCode)
            tracker.completed.incrementAndGet()
        } catch (ex: DemoApiException) {
            httpStatus = ex.httpStatus
            errorCode = ex.errorCode
            errorMsg = ex.message
            traceId = ex.traceId
            result = if (ex.errorCode != null) ActionResult.BIZ_ERROR else ActionResult.HTTP_ERROR
            claimRegistry.recordFailure(task.docType, task.docCode)
            tracker.failed.incrementAndGet()
        } catch (ex: Exception) {
            httpStatus = 500
            errorMsg = ex.message
            result = ActionResult.HTTP_ERROR
            claimRegistry.recordFailure(task.docType, task.docCode)
            tracker.failed.incrementAndGet()
        } finally {
            val apiMs = (System.currentTimeMillis() - apiStart).coerceAtLeast(0L)
            tracker.totalActions.incrementAndGet()
            tracker.totalThinkMs.addAndGet(thinkMs)
            tracker.totalApiMs.addAndGet(apiMs)

            val actionEntry = ActionLogEntry(
                runId = runId,
                scenario = configManager.currentScenario(),
                role = cfg.role,
                actor = cfg.actor,
                worker = workerName,
                action = task.action,
                docType = task.docType,
                docCode = task.docCode,
                refCodes = task.refCodes,
                fromStatus = task.fromStatus,
                toStatus = if (result == ActionResult.SUCCESS || result == ActionResult.INJECTED) actualToStatus else null,
                waitMs = waitMs,
                thinkMs = thinkMs,
                apiMs = apiMs,
                result = result,
                httpStatus = httpStatus,
                errorCode = errorCode,
                errorMsg = errorMsg,
                traceId = traceId,
            )
            eventLogger.recordAction(actionEntry)
            documentTracker.recordAction(actionEntry)

            if (result == ActionResult.SUCCESS &&
                cfg.duplicateSubmitRate > 0.0 &&
                java.util.concurrent.ThreadLocalRandom.current().nextDouble() < cfg.duplicateSubmitRate
            ) {
                injectDuplicateSubmit(handler, cfg, workerName, task)
            }
        }
    }

    private fun injectDuplicateSubmit(
        handler: RoleHandler,
        cfg: RoleConfig,
        workerName: String,
        task: PendingTask,
    ) {
        val start = System.currentTimeMillis()
        var dupResult = ActionResult.BIZ_ERROR
        var httpStatus = 200
        var errorCode: Int? = null
        var errorMsg: String? = "重复提交未被拦截"
        var traceId: String? = null
        try {
            handler.execute(task, cfg, runId, http)
        } catch (ex: DemoApiException) {
            httpStatus = ex.httpStatus
            errorCode = ex.errorCode
            errorMsg = ex.message
            traceId = ex.traceId
            dupResult = if (ex.httpStatus >= 500) ActionResult.HTTP_ERROR else ActionResult.INJECTED
        } catch (ex: Exception) {
            httpStatus = 500
            errorMsg = ex.message
            dupResult = ActionResult.HTTP_ERROR
        }
        val apiMs = (System.currentTimeMillis() - start).coerceAtLeast(0L)
        eventLogger.recordAction(
            ActionLogEntry(
                runId = runId,
                scenario = configManager.currentScenario(),
                role = cfg.role,
                actor = cfg.actor,
                worker = workerName,
                action = "${task.action}.duplicate",
                docType = task.docType,
                docCode = task.docCode,
                refCodes = task.refCodes,
                fromStatus = task.fromStatus,
                waitMs = 0L,
                thinkMs = 0L,
                apiMs = apiMs,
                result = dupResult,
                httpStatus = httpStatus,
                errorCode = errorCode,
                errorMsg = errorMsg,
                traceId = traceId,
            ),
        )
    }

    private fun emitHeartbeats() {
        val scenario = configManager.currentScenario()
        roleStats().forEach { s ->
            eventLogger.heartbeat(
                runId = runId,
                scenario = scenario,
                role = s.role,
                activeWorkers = s.activeWorkers,
                backlog = s.backlog,
                completed = s.completed,
                failed = s.failed,
            )
        }
    }

    private fun isInShift(cfg: RoleConfig): Boolean {
        if (!cfg.shift.enabled) return true
        val zone = runCatching { ZoneId.of(cfg.shift.timezone) }.getOrDefault(ZoneId.of("Asia/Shanghai"))
        val hour = ZonedDateTime.now(zone).hour
        val start = cfg.shift.startHour
        val end = cfg.shift.endHour
        return if (start <= end) hour in start until end else (hour >= start || hour < end)
    }

    private fun newRunId(): String =
        LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))

    @PreDestroy
    fun shutdown() {
        running.set(false)
        scheduler.shutdownNow()
        workerPool.shutdownNow()
    }
}
