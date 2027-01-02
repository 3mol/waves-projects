package cc.miaooo.waves.common.lock

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.ObjectProvider
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 基于 `StringRedisTemplate` 的轻量分布式锁实现（兼容 GraalVM Native Image 与未来 Redis Cluster）。
 *
 * 特性：
 * - 单键与多 ID/单据号批量加锁：规范化去重 + 字典序升序逐个 `SET NX PX`（零 `CROSSSLOT`），
 *   中途任一失败立即逆序执行 Lua token 校验 `DEL` 原子回滚；
 * - Watchdog 自动续期：按 `ttl / 3` 周期执行 Lua token 校验 `PEXPIRE`，受 `maxHold` 封顶防止死锁；
 * - 定时任务双 Key 解耦：互斥 Key 与 `:cadence` 冷却 Key 分离，仅定时任务读写冷却 Key，异常不写冷却。
 */
class RedisDistributedLock(
    private val redisTemplateProvider: ObjectProvider<StringRedisTemplate>,
    private val properties: WavesDistributedLockProperties,
    private val meterRegistry: MeterRegistry? = null,
    private val clock: Clock = Clock.systemUTC(),
) : DistributedLock, RedisLockBackend, DisposableBean {

    private val log = LoggerFactory.getLogger(javaClass)

    private val renewThreadSeq = AtomicInteger(1)
    private val renewScheduler: ScheduledExecutorService by lazy {
        val poolSize = properties.renewPoolSize.coerceAtLeast(1)
        Executors.newScheduledThreadPool(poolSize) { r ->
            Thread(r, "waves-lock-watchdog-${renewThreadSeq.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
    }

    override fun isAvailable(): Boolean = redisTemplateProvider.ifAvailable != null

    override fun asDistributedLock(): DistributedLock = this

    override fun tryLockAll(
        keys: Collection<String>,
        ttl: Duration,
        maxHold: Duration,
        waitTimeout: Duration,
    ): LockHandle? {
        val normalized = DistributedLockKeys.normalizeKeys(keys)
        if (normalized.isEmpty()) return NoOpLockHandle
        val redis = redisTemplateProvider.ifAvailable
            ?: throw IllegalStateException("StringRedisTemplate 不可用")
        val result = acquireBatch(redis, normalized, ttl, maxHold, waitTimeout)
        return result.handle
    }

    override fun <T> withLocks(
        keys: Collection<String>,
        ttl: Duration,
        maxHold: Duration,
        waitTimeout: Duration,
        action: () -> T,
    ): LockExecutionResult<T> {
        val normalized = DistributedLockKeys.normalizeKeys(keys)
        if (normalized.isEmpty()) {
            return LockExecutionResult.Executed(action())
        }
        val metricTag = DistributedLockKeys.metricTag(normalized)
        val redis = redisTemplateProvider.ifAvailable
            ?: return handleBackendFailure(metricTag, IllegalStateException("StringRedisTemplate 不可用"), action)

        val attempt = try {
            acquireBatch(redis, normalized, ttl, maxHold, waitTimeout)
        } catch (ex: Exception) {
            return handleBackendFailure(metricTag, ex, action)
        }

        val handle = attempt.handle
            ?: return LockExecutionResult.Skipped(LockSkipReason.ALREADY_LOCKED)

        val startNanos = System.nanoTime()
        return try {
            LockExecutionResult.Executed(action())
        } finally {
            recordHoldDuration(metricTag, startNanos)
            handle.unlock()
        }
    }

    override fun <T> withScheduledLock(
        key: String,
        ttl: Duration,
        cadenceCooldown: Duration,
        maxHold: Duration,
        action: () -> T,
    ): LockExecutionResult<T> {
        val normalizedKey = DistributedLockKeys.normalizeKey(key)
        val metricTag = DistributedLockKeys.metricTag(listOf(normalizedKey))
        val redis = redisTemplateProvider.ifAvailable
            ?: return handleBackendFailure(metricTag, IllegalStateException("StringRedisTemplate 不可用"), action)

        val cooldownMs = cadenceCooldown.toMillis().coerceAtLeast(0L)
        val fullKey = formatFullKey(normalizedKey)
        val cadenceKey = "$fullKey:cadence"

        if (cooldownMs > 0L) {
            val inCooldown = try {
                redis.hasKey(cadenceKey) == true
            } catch (ex: Exception) {
                return handleBackendFailure(metricTag, ex, action)
            }
            if (inCooldown) {
                recordAttempt(metricTag, "cooldown")
                return LockExecutionResult.Skipped(LockSkipReason.CADENCE_COOLDOWN)
            }
        }

        val attempt = try {
            acquireBatch(redis, listOf(normalizedKey), ttl, maxHold, Duration.ZERO)
        } catch (ex: Exception) {
            return handleBackendFailure(metricTag, ex, action)
        }

        val handle = attempt.handle
            ?: return LockExecutionResult.Skipped(LockSkipReason.ALREADY_LOCKED)

        val startNanos = System.nanoTime()
        var succeeded = false
        return try {
            val result = action()
            succeeded = true
            LockExecutionResult.Executed(result)
        } finally {
            if (succeeded && cooldownMs > 0L) {
                runCatching {
                    redis.opsForValue().set(cadenceKey, handle.ownerToken, Duration.ofMillis(cooldownMs))
                }.onFailure {
                    log.warn("写入定时任务节拍冷却 key 失败 key={}: {}", cadenceKey, it.message)
                }
            }
            recordHoldDuration(metricTag, startNanos)
            handle.unlock()
        }
    }

    override fun destroy() {
        runCatching {
            renewScheduler.shutdownNow()
        }
    }

    private data class BatchAcquireOutcome(val handle: LockHandle?)

    private fun acquireBatch(
        redis: StringRedisTemplate,
        normalizedKeys: List<String>,
        ttl: Duration,
        maxHold: Duration,
        waitTimeout: Duration,
    ): BatchAcquireOutcome {
        require(normalizedKeys.size <= properties.maxBatchKeys) {
            "单次批量加锁 key 数量(${normalizedKeys.size})超过上限(${properties.maxBatchKeys})"
        }
        val ttlMs = resolveTtlMs(ttl)
        val maxHoldMs = resolveMaxHoldMs(ttlMs, maxHold)
        val waitMs = waitTimeout.toMillis().coerceAtLeast(0L)
        val deadline = clock.millis() + waitMs
        val metricTag = DistributedLockKeys.metricTag(normalizedKeys)
        val fullKeys = normalizedKeys.map(::formatFullKey)
        val ownerToken = UUID.randomUUID().toString()

        while (true) {
            val acquiredFullKeys = ArrayList<String>(fullKeys.size)
            var allAcquired = true
            try {
                for (fullKey in fullKeys) {
                    val ok = redis.opsForValue().setIfAbsent(fullKey, ownerToken, Duration.ofMillis(ttlMs))
                    if (ok == true) {
                        acquiredFullKeys.add(fullKey)
                    } else {
                        allAcquired = false
                        break
                    }
                }
            } catch (ex: Exception) {
                rollbackKeys(redis, acquiredFullKeys, ownerToken)
                throw ex
            }

            if (allAcquired) {
                recordAttempt(metricTag, "acquired")
                val handle = RedisLockHandle(
                    redis = redis,
                    logicalKeys = normalizedKeys,
                    fullKeys = fullKeys,
                    ownerToken = ownerToken,
                    ttlMs = ttlMs,
                    maxHoldMs = maxHoldMs,
                )
                handle.startWatchdogIfNeeded()
                return BatchAcquireOutcome(handle)
            }

            rollbackKeys(redis, acquiredFullKeys, ownerToken)

            val remaining = deadline - clock.millis()
            if (waitMs <= 0L || remaining <= 0L || Thread.currentThread().isInterrupted) {
                recordAttempt(metricTag, "contended")
                return BatchAcquireOutcome(null)
            }
            sleepJitter(remaining)
        }
    }

    private fun rollbackKeys(redis: StringRedisTemplate, fullKeys: List<String>, ownerToken: String) {
        for (fullKey in fullKeys.asReversed()) {
            runCatching {
                redis.execute(UNLOCK_SCRIPT, listOf(fullKey), ownerToken)
            }.onFailure {
                log.warn("回滚/释放分布式锁失败 key={}: {}", fullKey, it.message)
            }
        }
    }

    private fun <T> handleBackendFailure(
        metricTag: String,
        ex: Exception,
        action: () -> T,
    ): LockExecutionResult<T> {
        return when (properties.failPolicy) {
            LockFailPolicy.FAIL_CLOSED -> {
                log.warn("分布式锁后端异常（FAIL_CLOSED 跳过执行）lock={}: {}", metricTag, ex.message)
                recordAttempt(metricTag, "error")
                LockExecutionResult.Skipped(LockSkipReason.BACKEND_ERROR, ex.message)
            }
            LockFailPolicy.FAIL_OPEN -> {
                log.warn("分布式锁后端异常（FAIL_OPEN 降级直行）lock={}: {}", metricTag, ex.message)
                recordAttempt(metricTag, "fail_open")
                LockExecutionResult.Executed(action())
            }
        }
    }

    private fun formatFullKey(logicalKey: String): String {
        val prefix = properties.keyPrefix.trim().trimEnd(':')
        return if (prefix.isEmpty()) logicalKey else "$prefix:$logicalKey"
    }

    private fun resolveTtlMs(ttl: Duration): Long {
        val candidate = ttl.toMillis()
        return if (candidate > 0L) candidate else properties.defaultTtlMs.coerceAtLeast(100L)
    }

    private fun resolveMaxHoldMs(ttlMs: Long, maxHold: Duration): Long {
        val candidate = maxHold.toMillis()
        val effective = if (candidate > 0L) candidate else properties.defaultMaxHoldMs
        return effective.coerceAtLeast(ttlMs)
    }

    private fun sleepJitter(remainingMs: Long) {
        val minDelay = properties.retryMinDelayMs.coerceAtLeast(1L)
        val maxDelay = properties.retryMaxDelayMs.coerceAtLeast(minDelay)
        val jitter = if (minDelay == maxDelay) {
            minDelay
        } else {
            ThreadLocalRandom.current().nextLong(minDelay, maxDelay + 1L)
        }
        val sleepMs = jitter.coerceAtMost(remainingMs.coerceAtLeast(1L))
        try {
            Thread.sleep(sleepMs)
        } catch (ex: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun recordAttempt(lockTag: String, outcome: String) {
        meterRegistry?.counter(
            "waves_distributed_lock_attempts_total",
            Tags.of("backend", BACKEND, "lock", lockTag, "outcome", outcome),
        )?.increment()
    }

    private fun recordHoldDuration(lockTag: String, startNanos: Long) {
        meterRegistry?.timer(
            "waves_distributed_lock_hold_duration",
            Tags.of("backend", BACKEND, "lock", lockTag),
        )?.record(Duration.ofNanos(System.nanoTime() - startNanos))
    }

    private inner class RedisLockHandle(
        private val redis: StringRedisTemplate,
        logicalKeys: List<String>,
        private val fullKeys: List<String>,
        override val ownerToken: String,
        private val ttlMs: Long,
        private val maxHoldMs: Long,
    ) : LockHandle {
        override val keys: List<String> = logicalKeys
        private val released = AtomicBoolean(false)
        private val maxHoldDeadline = clock.millis() + maxHoldMs

        @Volatile
        private var renewFuture: ScheduledFuture<*>? = null

        fun startWatchdogIfNeeded() {
            if (!properties.renewEnabled || maxHoldMs <= ttlMs) return
            val periodMs = (ttlMs / 3L).coerceAtLeast(500L)
            renewFuture = renewScheduler.scheduleAtFixedRate(
                { renewOnce() },
                periodMs,
                periodMs,
                TimeUnit.MILLISECONDS,
            )
        }

        private fun renewOnce() {
            if (released.get()) {
                renewFuture?.cancel(false)
                return
            }
            if (clock.millis() >= maxHoldDeadline) {
                log.warn("分布式锁达到 maxHold 上限停止续期 keys={}", keys)
                renewFuture?.cancel(false)
                return
            }
            var stillOwned = 0
            for (fullKey in fullKeys) {
                val res = runCatching {
                    redis.execute(RENEW_SCRIPT, listOf(fullKey), ownerToken, ttlMs.toString())
                }.onFailure {
                    log.warn("分布式锁续期失败 key={}: {}", fullKey, it.message)
                }.getOrNull()
                if (res == 1L) stillOwned++
            }
            if (stillOwned == 0) {
                renewFuture?.cancel(false)
            }
        }

        override fun unlock() {
            if (!released.compareAndSet(false, true)) return
            renewFuture?.cancel(false)
            rollbackKeys(redis, fullKeys, ownerToken)
        }
    }

    companion object {
        const val BACKEND = "redis"

        val UNLOCK_SCRIPT: DefaultRedisScript<Long> = DefaultRedisScript<Long>().apply {
            setScriptText(
                "if redis.call('get', KEYS[1]) == ARGV[1] then " +
                    "return redis.call('del', KEYS[1]) " +
                    "else return 0 end",
            )
            resultType = Long::class.java
        }

        val RENEW_SCRIPT: DefaultRedisScript<Long> = DefaultRedisScript<Long>().apply {
            setScriptText(
                "if redis.call('get', KEYS[1]) == ARGV[1] then " +
                    "return redis.call('pexpire', KEYS[1], ARGV[2]) " +
                    "else return 0 end",
            )
            resultType = Long::class.java
        }
    }
}
