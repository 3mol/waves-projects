package cc.miaooo.waves.common.lock

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 进程内分布式锁实现（用于 `in-memory` profile、`waves.lock.enabled=false` 及单元测试）。
 *
 * 与 [RedisDistributedLock] 保持一致的契约：
 * - 多键自动去重、按字典序排序、原子全量获取或全量回滚；
 * - 支持 `waitTimeout` 抖动重试；
 * - 支持定时任务双 Key 节拍冷却（异常不写冷却，手动触发不检查冷却）。
 */
class LocalDistributedLock(
    private val properties: WavesDistributedLockProperties = WavesDistributedLockProperties(),
    private val meterRegistry: MeterRegistry? = null,
    private val clock: Clock = Clock.systemUTC(),
) : DistributedLock {

    private data class LockEntry(
        val ownerToken: String,
        val expiresAtMillis: Long,
    )

    private val mutex = Any()
    private val locks = mutableMapOf<String, LockEntry>()
    private val cadenceDeadlines = mutableMapOf<String, Long>()

    override fun tryLockAll(
        keys: Collection<String>,
        ttl: Duration,
        maxHold: Duration,
        waitTimeout: Duration,
    ): LockHandle? {
        val normalized = DistributedLockKeys.normalizeKeys(keys)
        if (normalized.isEmpty()) return NoOpLockHandle
        require(normalized.size <= properties.maxBatchKeys) {
            "单次批量加锁 key 数量(${normalized.size})超过上限(${properties.maxBatchKeys})"
        }
        val ttlMs = resolveTtlMs(ttl)
        val waitMs = waitTimeout.toMillis().coerceAtLeast(0L)
        val deadline = clock.millis() + waitMs
        val metricTag = DistributedLockKeys.metricTag(normalized)
        val ownerToken = UUID.randomUUID().toString()

        while (true) {
            val acquired = synchronized(mutex) {
                val now = clock.millis()
                pruneExpiredLocked(now)
                if (normalized.any { locks.containsKey(it) }) {
                    false
                } else {
                    val expiresAt = now + ttlMs
                    for (k in normalized) {
                        locks[k] = LockEntry(ownerToken, expiresAt)
                    }
                    true
                }
            }
            if (acquired) {
                recordAttempt(metricTag, "acquired")
                return LocalLockHandle(normalized, ownerToken)
            }
            val remaining = deadline - clock.millis()
            if (waitMs <= 0L || remaining <= 0L) {
                recordAttempt(metricTag, "contended")
                return null
            }
            sleepJitter(remaining)
        }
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
        val handle = tryLockAll(normalized, ttl, maxHold, waitTimeout)
            ?: return LockExecutionResult.Skipped(LockSkipReason.ALREADY_LOCKED)
        val metricTag = DistributedLockKeys.metricTag(normalized)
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
        val cooldownMs = cadenceCooldown.toMillis().coerceAtLeast(0L)

        if (cooldownMs > 0L) {
            val inCooldown = synchronized(mutex) {
                val now = clock.millis()
                pruneExpiredLocked(now)
                cadenceDeadlines.containsKey(normalizedKey)
            }
            if (inCooldown) {
                recordAttempt(metricTag, "cooldown")
                return LockExecutionResult.Skipped(LockSkipReason.CADENCE_COOLDOWN)
            }
        }

        val handle = tryLockAll(listOf(normalizedKey), ttl, maxHold, Duration.ZERO)
            ?: return LockExecutionResult.Skipped(LockSkipReason.ALREADY_LOCKED)

        val startNanos = System.nanoTime()
        var succeeded = false
        return try {
            val result = action()
            succeeded = true
            LockExecutionResult.Executed(result)
        } finally {
            if (succeeded && cooldownMs > 0L) {
                synchronized(mutex) {
                    cadenceDeadlines[normalizedKey] = clock.millis() + cooldownMs
                }
            }
            recordHoldDuration(metricTag, startNanos)
            handle.unlock()
        }
    }

    private fun pruneExpiredLocked(nowMillis: Long) {
        locks.entries.removeIf { it.value.expiresAtMillis <= nowMillis }
        cadenceDeadlines.entries.removeIf { it.value <= nowMillis }
    }

    private fun resolveTtlMs(ttl: Duration): Long {
        val candidate = ttl.toMillis()
        return if (candidate > 0L) candidate else properties.defaultTtlMs.coerceAtLeast(100L)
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

    private inner class LocalLockHandle(
        override val keys: List<String>,
        override val ownerToken: String,
    ) : LockHandle {
        private val released = AtomicBoolean(false)

        override fun unlock() {
            if (!released.compareAndSet(false, true)) return
            synchronized(mutex) {
                for (key in keys.asReversed()) {
                    val entry = locks[key]
                    if (entry != null && entry.ownerToken == ownerToken) {
                        locks.remove(key)
                    }
                }
            }
        }
    }

    companion object {
        const val BACKEND = "local"
    }
}
