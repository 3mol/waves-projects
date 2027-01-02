package cc.miaooo.waves.eventing.dlt

import cc.miaooo.waves.common.dto.PageResponse
import java.time.Instant

enum class DltStatus {
    OPEN,
    REPLAYED,
    IGNORED,
}

data class DeadLetterRecord(
    val id: Long,
    val originalTopic: String,
    val originalPartition: Int,
    val originalOffset: Long,
    val dltTopic: String,
    val consumerGroup: String,
    val eventId: String?,
    val eventKey: String?,
    val eventType: String?,
    val payloadJson: String,
    val traceparent: String?,
    val exceptionClass: String?,
    val exceptionMessage: String?,
    val stacktrace: String?,
    val status: DltStatus,
    val replayCount: Int,
    val replayedAt: Instant?,
    val resolutionNote: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class NewDeadLetterEvent(
    val originalTopic: String,
    val originalPartition: Int,
    val originalOffset: Long,
    val dltTopic: String,
    val consumerGroup: String,
    val eventId: String?,
    val eventKey: String?,
    val eventType: String?,
    val payloadJson: String,
    val traceparent: String?,
    val exceptionClass: String?,
    val exceptionMessage: String?,
    val stacktrace: String?,
    val createdAt: Instant = Instant.now(),
)

data class DltReplayBatchRequest(
    val ids: List<Long> = emptyList(),
)

data class DltReplayFailure(
    val id: Long,
    val reason: String,
)

data class DltReplayBatchResult(
    val requested: Int,
    val succeeded: Int,
    val failed: Int,
    val failures: List<DltReplayFailure>,
)

data class DltIgnoreRequest(
    val note: String? = null,
)

interface DltArchiveStore {
    fun insertIgnoreDuplicate(event: NewDeadLetterEvent): Long?
    fun findById(id: Long): DeadLetterRecord?
    fun list(status: DltStatus?, topic: String?, page: Int, size: Int): PageResponse<DeadLetterRecord>
    fun markReplayed(id: Long, replayedAt: Instant = Instant.now()): DeadLetterRecord?
    fun markIgnored(id: Long, note: String?, updatedAt: Instant = Instant.now()): DeadLetterRecord?
    fun countOpenByOriginalTopic(originalTopic: String): Long
    fun findDistinctTopics(): List<String> = emptyList()
}
