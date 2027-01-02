package cc.miaooo.waves.eventing.outbox

import cc.miaooo.waves.common.dto.PageResponse
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.support.GeneratedKeyHolder
import java.sql.PreparedStatement
import java.sql.Statement
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant

class JdbcOutboxStore(
    private val jdbcTemplate: JdbcTemplate,
) : OutboxStore {

    private val supportsSkipLocked: Boolean by lazy {
        runCatching {
            jdbcTemplate.dataSource?.connection?.use { conn ->
                !conn.metaData.databaseProductName.equals("H2", ignoreCase = true)
            } ?: true
        }.getOrDefault(true)
    }

    private val rowMapper = RowMapper { rs, _ ->
        OutboxRecord(
            id = rs.getLong("id"),
            eventId = rs.getString("event_id"),
            topic = rs.getString("topic"),
            eventKey = rs.getString("event_key"),
            eventType = rs.getString("event_type"),
            payloadJson = rs.getString("payload_json"),
            traceparent = rs.getString("traceparent"),
            status = OutboxStatus.valueOf(rs.getString("status")),
            retryCount = rs.getInt("retry_count"),
            nextRetryAt = rs.getTimestamp("next_retry_at").toInstant(),
            lastError = rs.getString("last_error"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            sentAt = rs.getTimestamp("sent_at")?.toInstant(),
        )
    }

    override fun insert(event: NewOutboxEvent): Long {
        val nowTs = Timestamp.from(event.createdAt)
        val keyHolder = GeneratedKeyHolder()
        val sql = """
            INSERT INTO outbox_event (
                event_id, topic, event_key, event_type, payload_json, traceparent,
                status, retry_count, next_retry_at, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?)
        """.trimIndent()
        jdbcTemplate.update({ con ->
            val ps: PreparedStatement = con.prepareStatement(sql, arrayOf("id"))
            ps.setString(1, event.eventId)
            ps.setString(2, event.topic)
            ps.setString(3, event.eventKey)
            ps.setString(4, event.eventType)
            ps.setString(5, event.payloadJson)
            ps.setString(6, event.traceparent)
            ps.setTimestamp(7, nowTs)
            ps.setTimestamp(8, nowTs)
            ps
        }, keyHolder)
        return keyHolder.key?.toLong() ?: 0L
    }

    override fun claimPendingBatch(limit: Int, now: Instant): List<OutboxRecord> {
        val lockClause = if (supportsSkipLocked) "FOR UPDATE SKIP LOCKED" else "FOR UPDATE"
        val sql = """
            SELECT id, event_id, topic, event_key, event_type, payload_json, traceparent,
                   status, retry_count, next_retry_at, last_error, created_at, sent_at
            FROM outbox_event o
            WHERE o.status = 'PENDING' AND o.next_retry_at <= ?
              AND NOT EXISTS (
                  SELECT 1 FROM outbox_event prev
                  WHERE prev.status = 'PENDING' AND prev.event_key = o.event_key AND prev.id < o.id
              )
            ORDER BY o.id ASC
            LIMIT ?
            $lockClause
        """.trimIndent()
        return jdbcTemplate.query(sql, rowMapper, Timestamp.from(now), limit)
    }

    override fun markSent(id: Long, sentAt: Instant) {
        jdbcTemplate.update(
            "UPDATE outbox_event SET status = 'SENT', sent_at = ?, last_error = NULL WHERE id = ?",
            Timestamp.from(sentAt),
            id,
        )
    }

    override fun markRetryOrDead(
        id: Long,
        nextRetryCount: Int,
        maxRetries: Int,
        nextRetryAt: Instant,
        error: String,
    ) {
        val nextStatus = if (nextRetryCount >= maxRetries) OutboxStatus.DEAD.name else OutboxStatus.PENDING.name
        jdbcTemplate.update(
            """
            UPDATE outbox_event
            SET status = ?, retry_count = ?, next_retry_at = ?, last_error = ?
            WHERE id = ?
            """.trimIndent(),
            nextStatus,
            nextRetryCount,
            Timestamp.from(nextRetryAt),
            error.take(MAX_ERROR_LENGTH),
            id,
        )
    }

    override fun countByStatus(status: OutboxStatus): Long =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM outbox_event WHERE status = ?",
            Long::class.java,
            status.name,
        ) ?: 0L

    override fun oldestPendingAgeSeconds(now: Instant): Long {
        val oldest = jdbcTemplate.queryForObject(
            "SELECT MIN(created_at) FROM outbox_event WHERE status = 'PENDING'",
            Timestamp::class.java,
        ) ?: return 0L
        return Duration.between(oldest.toInstant(), now).seconds.coerceAtLeast(0L)
    }

    override fun findById(id: Long): OutboxRecord? =
        jdbcTemplate.query(
            """
            SELECT id, event_id, topic, event_key, event_type, payload_json, traceparent,
                   status, retry_count, next_retry_at, last_error, created_at, sent_at
            FROM outbox_event WHERE id = ?
            """.trimIndent(),
            rowMapper,
            id,
        ).firstOrNull()

    override fun list(status: OutboxStatus?, topic: String?, page: Int, size: Int): PageResponse<OutboxRecord> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 200)
        val whereClauses = mutableListOf<String>()
        val args = mutableListOf<Any>()
        if (status != null) {
            whereClauses.add("status = ?")
            args.add(status.name)
        }
        if (!topic.isNullOrBlank()) {
            whereClauses.add("topic = ?")
            args.add(topic.trim())
        }
        val whereSql = if (whereClauses.isEmpty()) "" else "WHERE ${whereClauses.joinToString(" AND ")}"

        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM outbox_event $whereSql",
            Long::class.java,
            *args.toTypedArray(),
        ) ?: 0L

        val dataArgs = args + listOf(safeSize, safePage * safeSize)
        val items = jdbcTemplate.query(
            """
            SELECT id, event_id, topic, event_key, event_type, payload_json, traceparent,
                   status, retry_count, next_retry_at, last_error, created_at, sent_at
            FROM outbox_event $whereSql
            ORDER BY id DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            rowMapper,
            *dataArgs.toTypedArray(),
        )

        return PageResponse(
            content = items,
            total = total,
            page = safePage,
            size = safeSize,
        )
    }

    override fun resetToPending(id: Long, now: Instant): Boolean {
        val updated = jdbcTemplate.update(
            """
            UPDATE outbox_event
            SET status = 'PENDING', retry_count = 0, next_retry_at = ?, last_error = NULL
            WHERE id = ? AND status = 'DEAD'
            """.trimIndent(),
            Timestamp.from(now),
            id,
        )
        return updated > 0
    }

    override fun deleteSentOlderThan(cutoff: Instant): Int =
        jdbcTemplate.update(
            "DELETE FROM outbox_event WHERE status = 'SENT' AND sent_at IS NOT NULL AND sent_at < ?",
            Timestamp.from(cutoff),
        )

    override fun findDistinctTopics(): List<String> =
        jdbcTemplate.queryForList(
            "SELECT DISTINCT topic FROM outbox_event ORDER BY topic ASC",
            String::class.java,
        ).filterNotNull()

    companion object {
        private const val MAX_ERROR_LENGTH = 4000
    }
}
