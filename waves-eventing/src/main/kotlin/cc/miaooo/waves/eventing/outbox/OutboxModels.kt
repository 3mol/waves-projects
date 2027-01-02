package cc.miaooo.waves.eventing.outbox

import cc.miaooo.waves.common.dto.PageResponse
import java.time.Instant

enum class OutboxStatus {
    PENDING,
    SENT,
    DEAD,
}

data class OutboxRecord(
    val id: Long,
    val eventId: String,
    val topic: String,
    val eventKey: String,
    val eventType: String,
    val payloadJson: String,
    val traceparent: String?,
    val status: OutboxStatus,
    val retryCount: Int,
    val nextRetryAt: Instant,
    val lastError: String?,
    val createdAt: Instant,
    val sentAt: Instant?,
)

data class NewOutboxEvent(
    val eventId: String,
    val topic: String,
    val eventKey: String,
    val eventType: String,
    val payloadJson: String,
    val traceparent: String?,
    val createdAt: Instant = Instant.now(),
)

interface OutboxStore {
    fun insert(event: NewOutboxEvent): Long
    fun claimPendingBatch(limit: Int, now: Instant = Instant.now()): List<OutboxRecord>
    fun markSent(id: Long, sentAt: Instant = Instant.now())
    fun markRetryOrDead(id: Long, nextRetryCount: Int, maxRetries: Int, nextRetryAt: Instant, error: String)
    fun countByStatus(status: OutboxStatus): Long
    fun oldestPendingAgeSeconds(now: Instant = Instant.now()): Long
    fun findById(id: Long): OutboxRecord?
    fun list(status: OutboxStatus?, topic: String?, page: Int, size: Int): PageResponse<OutboxRecord>
    fun resetToPending(id: Long, now: Instant = Instant.now()): Boolean
    fun deleteSentOlderThan(cutoff: Instant): Int
    fun findDistinctTopics(): List<String> = emptyList()
}
