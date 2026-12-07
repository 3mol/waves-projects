package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.inventory.entity.SellableRecalcQueueEntry
import java.time.LocalDateTime

interface SellableRecalcQueueRepository {
    fun enqueue(
        skuCode: String,
        reason: ChannelRecalcTriggerReason,
        referenceCode: String?,
        forceReport: Boolean,
        debounceMs: Long,
        maxWaitMs: Long,
        now: LocalDateTime,
    ): SellableRecalcQueueEntry

    fun findBySkuCode(skuCode: String): SellableRecalcQueueEntry?

    fun findDueEntries(now: LocalDateTime, limit: Int): List<SellableRecalcQueueEntry>

    fun lockForUpdateSkipLocked(skuCode: String): SellableRecalcQueueEntry?

    fun completeIfVersionMatches(
        skuCode: String,
        expectedVersion: Long,
        now: LocalDateTime,
    ): Boolean

    fun <T> withSkuLock(skuCode: String, block: () -> T): T

    fun countPending(): Long
}
