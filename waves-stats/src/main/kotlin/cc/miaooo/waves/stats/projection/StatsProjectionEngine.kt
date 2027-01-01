package cc.miaooo.waves.stats.projection

import cc.miaooo.waves.stats.cache.StatsReadCache
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.entity.StatsDailyShopSales
import cc.miaooo.waves.stats.entity.StatsDailySkuSales
import cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot
import cc.miaooo.waves.stats.fact.StatsFactCodec
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.repository.StatsDailyOverviewRepository
import cc.miaooo.waves.stats.repository.StatsDailyShopSalesRepository
import cc.miaooo.waves.stats.repository.StatsDailySkuSalesRepository
import cc.miaooo.waves.stats.repository.StatsFactJournalRepository
import cc.miaooo.waves.stats.repository.StatsInventoryValuationRepository
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleAmount
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime

data class BatchApplyResult(
    val received: Int,
    val applied: Int,
    val skippedDuplicates: Int,
)

/**
 * 统计投影引擎：
 * - 增量路径：同事务内按 `(eventId, factSeq)` 幂等写入 `stats_fact_journal`，
 *   再由 [StatsBatchCoalescer] 内存合并后对 4 张宽表执行每个主键至多 1 次写入；
 * - 若本批包含历史日期（`< today`）补录/红冲事实，立即 `bumpVersion()` 失效长 TTL 历史缓存。
 */
@Service
class StatsProjectionEngine(
    private val factJournalRepository: StatsFactJournalRepository,
    private val overviewRepository: StatsDailyOverviewRepository,
    private val shopSalesRepository: StatsDailyShopSalesRepository,
    private val skuSalesRepository: StatsDailySkuSalesRepository,
    private val inventoryValuationRepository: StatsInventoryValuationRepository,
    private val factCodec: StatsFactCodec,
    private val readCache: StatsReadCache,
    private val clock: Clock,
) {

    @Transactional
    fun applyBatch(facts: List<StatsFactEvent>): BatchApplyResult {
        if (facts.isEmpty()) {
            return BatchApplyResult(received = 0, applied = 0, skippedDuplicates = 0)
        }

        val seenInBatch = hashSetOf<String>()
        val acceptedFacts = mutableListOf<StatsFactEvent>()
        var skipped = 0

        for (fact in facts) {
            val dedupKey = "${fact.eventId}:${fact.factSeq}"
            if (!seenInBatch.add(dedupKey)) {
                skipped++
                continue
            }
            val saved = factJournalRepository.saveIfAbsent(factCodec.toJournal(fact))
            if (saved == null) {
                skipped++
            } else {
                acceptedFacts.add(fact)
            }
        }

        if (acceptedFacts.isEmpty()) {
            return BatchApplyResult(received = facts.size, applied = 0, skippedDuplicates = skipped)
        }

        val coalesced = StatsBatchCoalescer.coalesce(acceptedFacts)
        applyCoalesced(coalesced, includeInventorySnapshot = true)

        val today = LocalDate.now(clock)
        if (acceptedFacts.any { it.statDate.isBefore(today) }) {
            readCache.bumpVersion()
        }

        return BatchApplyResult(
            received = facts.size,
            applied = acceptedFacts.size,
            skippedDuplicates = skipped,
        )
    }

    @Transactional
    fun apply(fact: StatsFactEvent): Boolean = applyBatch(listOf(fact)).applied == 1

    /**
     * 在单事务内清空目标区间（或全量）预聚合宽表并按标准事实列表重放重建。
     * 由 [StatsRebuildService] 跨 Bean 调用以确保 Spring `@Transactional` 代理生效。
     */
    @Transactional
    fun replaceProjectedTables(
        fromDate: LocalDate?,
        toDate: LocalDate?,
        facts: List<StatsFactEvent>,
    ): Int {
        val fullRebuild = fromDate == null && toDate == null
        if (fullRebuild) {
            overviewRepository.deleteAll()
            shopSalesRepository.deleteAll()
            skuSalesRepository.deleteAll()
            inventoryValuationRepository.deleteAll()
        } else {
            val start = requireNotNull(fromDate)
            val end = requireNotNull(toDate)
            overviewRepository.deleteByDateRange(start, end)
            shopSalesRepository.deleteByDateRange(start, end)
            skuSalesRepository.deleteByDateRange(start, end)
        }

        if (facts.isNotEmpty()) {
            val coalesced = StatsBatchCoalescer.coalesce(facts)
            applyCoalesced(coalesced, includeInventorySnapshot = fullRebuild)
        }
        return facts.size
    }

    private fun applyCoalesced(
        coalesced: CoalescedStatsDelta,
        includeInventorySnapshot: Boolean,
    ) {
        val now = LocalDateTime.now(clock)

        for ((statDate, delta) in coalesced.overviewDeltas.entries.sortedBy { it.key }) {
            val row = overviewRepository.findByDate(statDate) ?: StatsDailyOverview().apply {
                this.statDate = statDate
            }
            row.orderCount += delta.orderCount
            row.orderUnits += delta.orderUnits
            row.gmvEstimateBase = scaleAmount(row.gmvEstimateBase.add(delta.gmvEstimateBase))
            row.receivableBase = scaleAmount(row.receivableBase.add(delta.receivableBase))
            row.cogsBase = scaleAmount(row.cogsBase.add(delta.cogsBase))
            row.freightBase = scaleAmount(row.freightBase.add(delta.freightBase))
            row.purchaseInBase = scaleAmount(row.purchaseInBase.add(delta.purchaseInBase))
            row.purchaseReturnBase = scaleAmount(row.purchaseReturnBase.add(delta.purchaseReturnBase))
            row.extraCostBase = scaleAmount(row.extraCostBase.add(delta.extraCostBase))
            row.priceAdjustBase = scaleAmount(row.priceAdjustBase.add(delta.priceAdjustBase))
            row.costAdjustBase = scaleAmount(row.costAdjustBase.add(delta.costAdjustBase))
            row.shipmentsCompletedCount += delta.shipmentsCompletedCount
            row.transfersCompletedCount += delta.transfersCompletedCount
            row.transferItemsQty += delta.transferItemsQty
            row.updatedAt = now
            overviewRepository.save(row)
        }

        for ((key, delta) in coalesced.shopSalesDeltas.entries.sortedBy { "${it.key.statDate}|${it.key.salesPlatform}|${it.key.shopCode}" }) {
            val row = shopSalesRepository.findByKey(key.statDate, key.salesPlatform, key.shopCode)
                ?: StatsDailyShopSales().apply {
                    statDate = key.statDate
                    salesPlatform = key.salesPlatform
                    shopCode = key.shopCode
                }
            row.orderCount += delta.orderCount
            row.orderUnits += delta.orderUnits
            row.gmvEstimateBase = scaleAmount(row.gmvEstimateBase.add(delta.gmvEstimateBase))
            row.updatedAt = now
            shopSalesRepository.save(row)
        }

        for ((key, delta) in coalesced.skuSalesDeltas.entries.sortedBy { "${it.key.statDate}|${it.key.dimensionType}|${it.key.skuKey}" }) {
            val row = skuSalesRepository.findByKey(key.statDate, key.dimensionType, key.skuKey)
                ?: StatsDailySkuSales().apply {
                    statDate = key.statDate
                    dimensionType = key.dimensionType
                    skuKey = key.skuKey
                }
            row.salesQty += delta.salesQty
            row.revenueBase = scaleAmount(row.revenueBase.add(delta.revenueBase))
            row.cogsBase = scaleAmount(row.cogsBase.add(delta.cogsBase))
            row.adjustBase = scaleAmount(row.adjustBase.add(delta.adjustBase))
            row.updatedAt = now
            skuSalesRepository.save(row)
        }

        if (includeInventorySnapshot) {
            for (candidate in coalesced.inventorySnapshots.values.sortedWith(compareBy({ it.warehouseCode }, { it.skuCode }))) {
                val incoming = StatsInventoryValuationSnapshot().apply {
                    warehouseCode = candidate.warehouseCode
                    skuCode = candidate.skuCode
                    onHandQty = candidate.onHandQty
                    totalCostBase = candidate.totalCostBase
                    movingAvgUnitCost = candidate.movingAvgUnitCost
                    lastLedgerSeq = candidate.lastLedgerSeq
                    projectionEpoch = candidate.projectionEpoch
                    snapshotVersion = candidate.snapshotVersion
                    lastEventAt = candidate.lastEventAt
                    updatedAt = now
                }
                inventoryValuationRepository.saveIfNewer(incoming)
            }
        }
    }
}
