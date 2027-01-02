package cc.miaooo.waves.eventing.dlt

import cc.miaooo.waves.common.dto.PageResponse
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.support.GeneratedKeyHolder
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.time.Instant

class JdbcDltArchiveStore(
    private val jdbcTemplate: JdbcTemplate,
) : DltArchiveStore {

    private val rowMapper = RowMapper { rs, _ ->
        DeadLetterRecord(
            id = rs.getLong("id"),
            originalTopic = rs.getString("original_topic"),
            originalPartition = rs.getInt("original_partition"),
            originalOffset = rs.getLong("original_offset"),
            dltTopic = rs.getString("dlt_topic"),
            consumerGroup = rs.getString("consumer_group"),
            eventId = rs.getString("event_id"),
            eventKey = rs.getString("event_key"),
            eventType = rs.getString("event_type"),
            payloadJson = rs.getString("payload_json"),
            traceparent = rs.getString("traceparent"),
            exceptionClass = rs.getString("exception_class"),
            exceptionMessage = rs.getString("exception_message"),
            stacktrace = rs.getString("stacktrace"),
            status = DltStatus.valueOf(rs.getString("status")),
            replayCount = rs.getInt("replay_count"),
            replayedAt = rs.getTimestamp("replayed_at")?.toInstant(),
            resolutionNote = rs.getString("resolution_note"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
        )
    }

    override fun insertIgnoreDuplicate(event: NewDeadLetterEvent): Long? {
        val nowTs = Timestamp.from(event.createdAt)
        val keyHolder = GeneratedKeyHolder()
        val sql = """
            INSERT INTO dead_letter_event (
                original_topic, original_partition, original_offset, dlt_topic, consumer_group,
                event_id, event_key, event_type, payload_json, traceparent,
                exception_class, exception_message, stacktrace,
                status, replay_count, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', 0, ?, ?)
        """.trimIndent()
        return try {
            jdbcTemplate.update({ con ->
                val ps: PreparedStatement = con.prepareStatement(sql, arrayOf("id"))
                ps.setString(1, event.originalTopic)
                ps.setInt(2, event.originalPartition)
                ps.setLong(3, event.originalOffset)
                ps.setString(4, event.dltTopic)
                ps.setString(5, event.consumerGroup)
                ps.setString(6, event.eventId)
                ps.setString(7, event.eventKey)
                ps.setString(8, event.eventType)
                ps.setString(9, event.payloadJson)
                ps.setString(10, event.traceparent)
                ps.setString(11, event.exceptionClass)
                ps.setString(12, event.exceptionMessage?.take(MAX_MESSAGE_LENGTH))
                ps.setString(13, event.stacktrace?.take(MAX_STACKTRACE_LENGTH))
                ps.setTimestamp(14, nowTs)
                ps.setTimestamp(15, nowTs)
                ps
            }, keyHolder)
            keyHolder.key?.toLong() ?: 0L
        } catch (_: DuplicateKeyException) {
            null
        }
    }

    override fun findById(id: Long): DeadLetterRecord? =
        jdbcTemplate.query(
            "$SELECT_COLUMNS FROM dead_letter_event WHERE id = ?",
            rowMapper,
            id,
        ).firstOrNull()

    override fun list(status: DltStatus?, topic: String?, page: Int, size: Int): PageResponse<DeadLetterRecord> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 200)
        val whereClauses = mutableListOf<String>()
        val args = mutableListOf<Any>()
        if (status != null) {
            whereClauses.add("status = ?")
            args.add(status.name)
        }
        if (!topic.isNullOrBlank()) {
            whereClauses.add("original_topic = ?")
            args.add(topic.trim())
        }
        val whereSql = if (whereClauses.isEmpty()) "" else "WHERE ${whereClauses.joinToString(" AND ")}"

        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM dead_letter_event $whereSql",
            Long::class.java,
            *args.toTypedArray(),
        ) ?: 0L

        val dataArgs = args + listOf(safeSize, safePage * safeSize)
        val items = jdbcTemplate.query(
            """
            $SELECT_COLUMNS
            FROM dead_letter_event $whereSql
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

    override fun markReplayed(id: Long, replayedAt: Instant): DeadLetterRecord? {
        val ts = Timestamp.from(replayedAt)
        jdbcTemplate.update(
            """
            UPDATE dead_letter_event
            SET status = 'REPLAYED', replay_count = replay_count + 1, replayed_at = ?, updated_at = ?
            WHERE id = ?
            """.trimIndent(),
            ts,
            ts,
            id,
        )
        return findById(id)
    }

    override fun markIgnored(id: Long, note: String?, updatedAt: Instant): DeadLetterRecord? {
        val ts = Timestamp.from(updatedAt)
        jdbcTemplate.update(
            """
            UPDATE dead_letter_event
            SET status = 'IGNORED', resolution_note = ?, updated_at = ?
            WHERE id = ?
            """.trimIndent(),
            note,
            ts,
            id,
        )
        return findById(id)
    }

    override fun countOpenByOriginalTopic(originalTopic: String): Long =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM dead_letter_event WHERE status = 'OPEN' AND original_topic = ?",
            Long::class.java,
            originalTopic,
        ) ?: 0L

    override fun findDistinctTopics(): List<String> =
        jdbcTemplate.queryForList(
            "SELECT DISTINCT original_topic FROM dead_letter_event ORDER BY original_topic ASC",
            String::class.java,
        ).filterNotNull()

    companion object {
        private const val MAX_MESSAGE_LENGTH = 4000
        private const val MAX_STACKTRACE_LENGTH = 16_000
        private val SELECT_COLUMNS = """
            SELECT id, original_topic, original_partition, original_offset, dlt_topic, consumer_group,
                   event_id, event_key, event_type, payload_json, traceparent,
                   exception_class, exception_message, stacktrace,
                   status, replay_count, replayed_at, resolution_note, created_at, updated_at
        """.trimIndent()
    }
}
