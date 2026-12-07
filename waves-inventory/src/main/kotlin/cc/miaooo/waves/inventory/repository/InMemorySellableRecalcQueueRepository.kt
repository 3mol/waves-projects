package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.inventory.entity.RecalcQueueStatus
import cc.miaooo.waves.inventory.entity.SellableRecalcQueueEntry
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

@Repository
@Profile("in-memory")
class InMemorySellableRecalcQueueRepository : SellableRecalcQueueRepository {

    private val entries = ConcurrentHashMap<String, SellableRecalcQueueEntry>()
    private val skuLocks = ConcurrentHashMap<String, ReentrantLock>()

    override fun enqueue(
        skuCode: String,
        reason: ChannelRecalcTriggerReason,
        referenceCode: String?,
        forceReport: Boolean,
        debounceMs: Long,
        maxWaitMs: Long,
        now: LocalDateTime,
    ): SellableRecalcQueueEntry {
        val normSku = skuCode.trim()
        require(normSku.isNotEmpty()) { "skuCode must not be blank" }
        val safeDebounceMs = debounceMs.coerceAtLeast(0L)
        val safeMaxWaitMs = maxWaitMs.coerceAtLeast(0L)
        val newDueAt = now.plusNanos(safeDebounceMs * NANOS_PER_MS)

        val result = entries.compute(normSku) { _, existing ->
            if (existing == null) {
                SellableRecalcQueueEntry().apply {
                    this.skuCode = normSku
                    this.status = RecalcQueueStatus.PENDING
                    this.reason = reason
                    this.referenceCode = referenceCode
                    this.forceReport = forceReport
                    this.earliestAt = now
                    this.dueAt = newDueAt
                    this.version = 1L
                    this.createdAt = now
                    this.updatedAt = now
                }
            } else if (existing.status == RecalcQueueStatus.DONE) {
                SellableRecalcQueueEntry().apply {
                    this.skuCode = normSku
                    this.status = RecalcQueueStatus.PENDING
                    this.reason = reason
                    this.referenceCode = referenceCode
                    this.forceReport = forceReport
                    this.earliestAt = now
                    this.dueAt = newDueAt
                    this.version = existing.version + 1L
                    this.createdAt = existing.createdAt
                    this.updatedAt = now
                }
            } else {
                val maxDue = existing.earliestAt.plusNanos(safeMaxWaitMs * NANOS_PER_MS)
                val clampedDue = if (newDueAt.isBefore(maxDue)) newDueAt else maxDue
                SellableRecalcQueueEntry().apply {
                    this.skuCode = normSku
                    this.status = RecalcQueueStatus.PENDING
                    this.reason = reason
                    this.referenceCode = referenceCode
                    this.forceReport = existing.forceReport || forceReport
                    this.earliestAt = existing.earliestAt
                    this.dueAt = clampedDue
                    this.version = existing.version + 1L
                    this.createdAt = existing.createdAt
                    this.updatedAt = now
                }
            }
        }!!
        return result.copy()
    }

    override fun findBySkuCode(skuCode: String): SellableRecalcQueueEntry? =
        entries[skuCode.trim()]?.copy()

    override fun findDueEntries(now: LocalDateTime, limit: Int): List<SellableRecalcQueueEntry> {
        if (limit <= 0) return emptyList()
        return entries.values
            .asSequence()
            .filter { it.status == RecalcQueueStatus.PENDING && !it.dueAt.isAfter(now) }
            .sortedBy { it.dueAt }
            .take(limit)
            .map { it.copy() }
            .toList()
    }

    override fun lockForUpdateSkipLocked(skuCode: String): SellableRecalcQueueEntry? {
        val current = entries[skuCode.trim()] ?: return null
        return if (current.status == RecalcQueueStatus.PENDING) current.copy() else null
    }

    override fun completeIfVersionMatches(
        skuCode: String,
        expectedVersion: Long,
        now: LocalDateTime,
    ): Boolean {
        var updated = false
        entries.computeIfPresent(skuCode.trim()) { _, existing ->
            if (existing.version == expectedVersion) {
                updated = true
                SellableRecalcQueueEntry().apply {
                    this.skuCode = existing.skuCode
                    this.status = RecalcQueueStatus.DONE
                    this.reason = existing.reason
                    this.referenceCode = existing.referenceCode
                    this.forceReport = false
                    this.earliestAt = existing.earliestAt
                    this.dueAt = existing.dueAt
                    this.version = existing.version
                    this.createdAt = existing.createdAt
                    this.updatedAt = now
                }
            } else {
                existing
            }
        }
        return updated
    }

    override fun <T> withSkuLock(skuCode: String, block: () -> T): T {
        val lock = skuLocks.computeIfAbsent(skuCode.trim()) { ReentrantLock() }
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }

    override fun countPending(): Long =
        entries.values.count { it.status == RecalcQueueStatus.PENDING }.toLong()

    private fun SellableRecalcQueueEntry.copy(): SellableRecalcQueueEntry {
        val src = this
        return SellableRecalcQueueEntry().apply {
            skuCode = src.skuCode
            status = src.status
            reason = src.reason
            referenceCode = src.referenceCode
            forceReport = src.forceReport
            earliestAt = src.earliestAt
            dueAt = src.dueAt
            version = src.version
            createdAt = src.createdAt
            updatedAt = src.updatedAt
        }
    }

    companion object {
        private const val NANOS_PER_MS = 1_000_000L
    }
}
