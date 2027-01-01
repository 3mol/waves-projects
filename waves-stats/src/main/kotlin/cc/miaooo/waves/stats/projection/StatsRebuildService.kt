package cc.miaooo.waves.stats.projection

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.cache.StatsReadCache
import cc.miaooo.waves.stats.fact.StatsFactCodec
import cc.miaooo.waves.stats.repository.StatsFactJournalRepository
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicBoolean

data class StatsRebuildResult(
    val fromDate: LocalDate?,
    val toDate: LocalDate?,
    val fullRebuild: Boolean,
    val replayedFacts: Int,
    val durationMs: Long,
)

/**
 * 基于 `stats_fact_journal` 的全量或按区间重放重建服务。
 */
@Service
class StatsRebuildService(
    private val factJournalRepository: StatsFactJournalRepository,
    private val factCodec: StatsFactCodec,
    private val projectionEngine: StatsProjectionEngine,
    private val projectionWriteLock: StatsProjectionWriteLock,
    private val readCache: StatsReadCache,
) {
    private val rebuilding = AtomicBoolean(false)

    fun rebuild(fromDate: LocalDate? = null, toDate: LocalDate? = null): StatsRebuildResult {
        validateDateRange(fromDate, toDate)
        if (!rebuilding.compareAndSet(false, true)) {
            throw BusinessException(
                BusinessException.STATS_REBUILD_IN_PROGRESS,
                "统计宽表正在重放重建中，请稍后再试",
            )
        }
        val startNs = System.nanoTime()
        return try {
            val fullRebuild = fromDate == null && toDate == null
            val replayed = projectionWriteLock.withLock {
                val journals = if (fullRebuild) {
                    factJournalRepository.findAllOrdered()
                } else {
                    factJournalRepository.findByDateRange(requireNotNull(fromDate), requireNotNull(toDate))
                }
                val facts = journals.map(factCodec::fromJournal)
                projectionEngine.replaceProjectedTables(fromDate, toDate, facts)
            }
            readCache.bumpVersion()
            val durationMs = (System.nanoTime() - startNs) / 1_000_000L
            StatsRebuildResult(
                fromDate = fromDate,
                toDate = toDate,
                fullRebuild = fullRebuild,
                replayedFacts = replayed,
                durationMs = durationMs,
            )
        } finally {
            rebuilding.set(false)
        }
    }

    private fun validateDateRange(fromDate: LocalDate?, toDate: LocalDate?) {
        if ((fromDate == null) != (toDate == null)) {
            throw BusinessException(
                BusinessException.STATS_INVALID_DATE_RANGE,
                "重放日期区间必须同时指定 fromDate 与 toDate，或同时留空执行全量重放",
            )
        }
        if (fromDate != null && toDate != null) {
            if (fromDate.isAfter(toDate)) {
                throw BusinessException(
                    BusinessException.STATS_INVALID_DATE_RANGE,
                    "重放起始日期不能晚于结束日期: fromDate=$fromDate, toDate=$toDate",
                )
            }
            val days = ChronoUnit.DAYS.between(fromDate, toDate) + 1
            if (days > MAX_RANGE_DAYS) {
                throw BusinessException(
                    BusinessException.STATS_INVALID_DATE_RANGE,
                    "单次重放跨度不能超过 $MAX_RANGE_DAYS 天（当前 $days 天）",
                )
            }
        }
    }

    companion object {
        const val MAX_RANGE_DAYS = 366L
    }
}
