package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.inventory.entity.RecalcQueueStatus
import cc.miaooo.waves.inventory.entity.SellableRecalcQueueEntry
import cc.miaooo.waves.inventory.repository.SellableRecalcQueueRepository
import org.springframework.context.annotation.Profile
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.LocalDateTime

@Repository
@Profile("db")
class JdbcSellableRecalcQueueRepository(
    private val jdbcTemplate: JdbcTemplate,
) : SellableRecalcQueueRepository {

    private val supportsSkipLocked: Boolean by lazy {
        runCatching {
            jdbcTemplate.dataSource?.connection?.use { conn ->
                !conn.metaData.databaseProductName.equals("H2", ignoreCase = true)
            } ?: true
        }.getOrDefault(true)
    }

    private val rowMapper = RowMapper { rs, _ ->
        SellableRecalcQueueEntry().apply {
            skuCode = rs.getString("sku_code")
            status = RecalcQueueStatus.valueOf(rs.getString("status"))
            reason = ChannelRecalcTriggerReason.valueOf(rs.getString("reason"))
            referenceCode = rs.getString("reference_code")
            forceReport = rs.getBoolean("force_report")
            earliestAt = rs.getTimestamp("earliest_at").toLocalDateTime()
            dueAt = rs.getTimestamp("due_at").toLocalDateTime()
            version = rs.getLong("version")
            createdAt = rs.getTimestamp("created_at").toLocalDateTime()
            updatedAt = rs.getTimestamp("updated_at").toLocalDateTime()
        }
    }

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
        val nowTs = Timestamp.valueOf(now)
        val dueTs = Timestamp.valueOf(now.plusNanos(debounceMs.coerceAtLeast(0L) * NANOS_PER_MS))
        val safeMaxWaitMs = maxWaitMs.coerceAtLeast(0L)

        val sql = """
            INSERT INTO sellable_recalc_queue (
                sku_code, status, reason, reference_code, force_report,
                earliest_at, due_at, version, created_at, updated_at
            ) VALUES (?, 'PENDING', ?, ?, ?, ?, ?, 1, ?, ?)
            ON CONFLICT (sku_code) DO UPDATE SET
                status = 'PENDING',
                reason = EXCLUDED.reason,
                reference_code = EXCLUDED.reference_code,
                force_report = CASE
                    WHEN sellable_recalc_queue.status = 'DONE' THEN EXCLUDED.force_report
                    ELSE (sellable_recalc_queue.force_report OR EXCLUDED.force_report)
                END,
                earliest_at = CASE
                    WHEN sellable_recalc_queue.status = 'DONE' THEN EXCLUDED.earliest_at
                    ELSE sellable_recalc_queue.earliest_at
                END,
                due_at = CASE
                    WHEN sellable_recalc_queue.status = 'DONE' THEN EXCLUDED.due_at
                    ELSE LEAST(
                        sellable_recalc_queue.earliest_at + (? * INTERVAL '1 millisecond'),
                        EXCLUDED.due_at
                    )
                END,
                version = sellable_recalc_queue.version + 1,
                updated_at = EXCLUDED.updated_at
            RETURNING sku_code, status, reason, reference_code, force_report,
                      earliest_at, due_at, version, created_at, updated_at
        """.trimIndent()

        return jdbcTemplate.query(
            sql,
            rowMapper,
            normSku,
            reason.name,
            referenceCode,
            forceReport,
            nowTs,
            dueTs,
            nowTs,
            nowTs,
            safeMaxWaitMs,
        ).first()
    }

    override fun findBySkuCode(skuCode: String): SellableRecalcQueueEntry? =
        jdbcTemplate.query(
            """
            SELECT sku_code, status, reason, reference_code, force_report,
                   earliest_at, due_at, version, created_at, updated_at
            FROM sellable_recalc_queue
            WHERE sku_code = ?
            """.trimIndent(),
            rowMapper,
            skuCode.trim(),
        ).firstOrNull()

    override fun findDueEntries(now: LocalDateTime, limit: Int): List<SellableRecalcQueueEntry> {
        if (limit <= 0) return emptyList()
        return jdbcTemplate.query(
            """
            SELECT sku_code, status, reason, reference_code, force_report,
                   earliest_at, due_at, version, created_at, updated_at
            FROM sellable_recalc_queue
            WHERE status = 'PENDING' AND due_at <= ?
            ORDER BY due_at ASC
            LIMIT ?
            """.trimIndent(),
            rowMapper,
            Timestamp.valueOf(now),
            limit,
        )
    }

    override fun lockForUpdateSkipLocked(skuCode: String): SellableRecalcQueueEntry? {
        val lockClause = if (supportsSkipLocked) "FOR UPDATE SKIP LOCKED" else "FOR UPDATE"
        return jdbcTemplate.query(
            """
            SELECT sku_code, status, reason, reference_code, force_report,
                   earliest_at, due_at, version, created_at, updated_at
            FROM sellable_recalc_queue
            WHERE sku_code = ? AND status = 'PENDING'
            $lockClause
            """.trimIndent(),
            rowMapper,
            skuCode.trim(),
        ).firstOrNull()
    }

    override fun completeIfVersionMatches(
        skuCode: String,
        expectedVersion: Long,
        now: LocalDateTime,
    ): Boolean {
        val updated = jdbcTemplate.update(
            """
            UPDATE sellable_recalc_queue
            SET status = 'DONE', force_report = FALSE, updated_at = ?
            WHERE sku_code = ? AND version = ?
            """.trimIndent(),
            Timestamp.valueOf(now),
            skuCode.trim(),
            expectedVersion,
        )
        return updated > 0
    }

    override fun <T> withSkuLock(skuCode: String, block: () -> T): T = block()

    override fun countPending(): Long =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sellable_recalc_queue WHERE status = 'PENDING'",
            Long::class.java,
        ) ?: 0L

    companion object {
        private const val NANOS_PER_MS = 1_000_000L
    }
}
