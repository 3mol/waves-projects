package cc.miaooo.waves.stats.repository

import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.entity.StatsDailyShopSales
import cc.miaooo.waves.stats.entity.StatsDailySkuSales
import cc.miaooo.waves.stats.entity.StatsFactJournal
import cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot
import java.time.LocalDate

interface StatsFactJournalRepository {
    /** 幂等插入；若 `(eventId, factSeq)` 已存在则返回 null，表示跳过。 */
    fun saveIfAbsent(entry: StatsFactJournal): StatsFactJournal?
    fun findByDateRange(fromDate: LocalDate, toDate: LocalDate): List<StatsFactJournal>
    fun findAllOrdered(): List<StatsFactJournal>
    fun count(): Long
}

interface StatsDailyOverviewRepository {
    fun findByDate(statDate: LocalDate): StatsDailyOverview?
    fun findByDateRange(fromDate: LocalDate, toDate: LocalDate): List<StatsDailyOverview>
    fun save(entry: StatsDailyOverview): StatsDailyOverview
    fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate)
    fun deleteAll()
}

interface StatsDailyShopSalesRepository {
    fun findByKey(statDate: LocalDate, salesPlatform: String, shopCode: String): StatsDailyShopSales?
    fun findByDateRange(
        fromDate: LocalDate,
        toDate: LocalDate,
        salesPlatform: String? = null,
    ): List<StatsDailyShopSales>
    fun save(entry: StatsDailyShopSales): StatsDailyShopSales
    fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate)
    fun deleteAll()
}

interface StatsDailySkuSalesRepository {
    fun findByKey(statDate: LocalDate, dimensionType: SkuDimensionType, skuKey: String): StatsDailySkuSales?
    fun findByDateRange(
        fromDate: LocalDate,
        toDate: LocalDate,
        dimensionType: SkuDimensionType,
    ): List<StatsDailySkuSales>
    fun save(entry: StatsDailySkuSales): StatsDailySkuSales
    fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate)
    fun deleteAll()
}

interface StatsInventoryValuationRepository {
    fun findByWarehouseAndSku(warehouseCode: String, skuCode: String): StatsInventoryValuationSnapshot?
    fun findAll(warehouseCode: String? = null): List<StatsInventoryValuationSnapshot>
    /** 单调防乱序：仅当 incoming.lastLedgerSeq >= existing.lastLedgerSeq（或不存在）时更新。 */
    fun saveIfNewer(incoming: StatsInventoryValuationSnapshot): StatsInventoryValuationSnapshot?
    fun deleteAll()
}
