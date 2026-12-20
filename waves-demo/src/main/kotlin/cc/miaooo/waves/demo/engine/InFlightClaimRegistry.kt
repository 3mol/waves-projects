package cc.miaooo.waves.demo.engine

import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * 本地领取锁（In-flight Claim）与失败单据指数退避注册表。
 */
@Component
class InFlightClaimRegistry {

    private data class BackoffEntry(
        val attempts: Int,
        val retryAfter: Instant,
    )

    private val claims = ConcurrentHashMap<String, Instant>()
    private val backoffs = ConcurrentHashMap<String, BackoffEntry>()

    fun key(docType: String, docCode: String): String = "$docType:$docCode"

    fun tryClaim(
        docType: String,
        docCode: String,
        now: Instant = Instant.now(),
        leaseMs: Long = 120_000L,
    ): Boolean {
        val k = key(docType, docCode)
        val bo = backoffs[k]
        if (bo != null && now.isBefore(bo.retryAfter)) {
            return false
        }
        var acquired = false
        claims.compute(k) { _, existing ->
            if (existing == null || now.isAfter(existing)) {
                acquired = true
                now.plusMillis(leaseMs)
            } else {
                existing
            }
        }
        return acquired
    }

    fun release(docType: String, docCode: String) {
        claims.remove(key(docType, docCode))
    }

    fun recordSuccess(docType: String, docCode: String) {
        val k = key(docType, docCode)
        claims.remove(k)
        backoffs.remove(k)
    }

    fun recordFailure(
        docType: String,
        docCode: String,
        now: Instant = Instant.now(),
        baseDelayMs: Long = 2_000L,
        maxDelayMs: Long = 60_000L,
        maxAttempts: Int = 5,
    ) {
        val k = key(docType, docCode)
        claims.remove(k)
        backoffs.compute(k) { _, prev ->
            val attempts = (prev?.attempts ?: 0) + 1
            val retryAfter = if (attempts >= maxAttempts) {
                Instant.MAX
            } else {
                val shift = (attempts - 1).coerceAtMost(6)
                val delay = min(baseDelayMs * (1L shl shift), maxDelayMs)
                now.plusMillis(delay)
            }
            BackoffEntry(attempts = attempts, retryAfter = retryAfter)
        }
    }

    fun isBackedOff(docType: String, docCode: String, now: Instant = Instant.now()): Boolean {
        val bo = backoffs[key(docType, docCode)] ?: return false
        return now.isBefore(bo.retryAfter)
    }

    fun clear() {
        claims.clear()
        backoffs.clear()
    }
}
