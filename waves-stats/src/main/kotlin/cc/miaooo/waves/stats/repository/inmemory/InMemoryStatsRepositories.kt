package cc.miaooo.waves.stats.repository.inmemory

import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.entity.StatsDailyShopSales
import cc.miaooo.waves.stats.entity.StatsDailySkuSales
import cc.miaooo.waves.stats.entity.StatsFactJournal
import cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot
import cc.miaooo.waves.stats.repository.StatsDailyOverviewRepository
import cc.miaooo.waves.stats.repository.StatsDailyShopSalesRepository
import cc.miaooo.waves.stats.repository.StatsDailySkuSalesRepository
import cc.miaooo.waves.stats.repository.StatsFactJournalRepository
import cc.miaooo.waves.stats.repository.StatsInventoryValuationRepository
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("in-memory")
class InMemoryStatsFactJournalRepository : StatsFactJournalRepository {
    private val idGen = AtomicLong(1L)
    private val byKey = ConcurrentHashMap<String, StatsFactJournal>()

    override fun saveIfAbsent(entry: StatsFactJournal): StatsFactJournal? {
        val key = "${entry.eventId}:${entry.factSeq}"
        var inserted: StatsFactJournal? = null
        byKey.computeIfAbsent(key) {
            entry.id = entry.id ?: idGen.getAndIncrement()
            inserted = entry
            entry
        }
        return inserted
    }

    override fun findByDateRange(fromDate: LocalDate, toDate: LocalDate): List<StatsFactJournal> =
        byKey.values
            .filter { !it.statDate.isBefore(fromDate) && !it.statDate.isAfter(toDate) }
            .sortedWith(compareBy({ it.statDate }, { it.id ?: 0L }))

    override fun findAllOrdered(): List<StatsFactJournal> =
        byKey.values.sortedWith(compareBy({ it.statDate }, { it.id ?: 0L }))

    override fun count(): Long = byKey.size.toLong()
}

@Repository
@Profile("in-memory")
class InMemoryStatsDailyOverviewRepository : StatsDailyOverviewRepository {
    private val store = ConcurrentHashMap<LocalDate, StatsDailyOverview>()

    override fun findByDate(statDate: LocalDate): StatsDailyOverview? = store[statDate]

    override fun findByDateRange(fromDate: LocalDate, toDate: LocalDate): List<StatsDailyOverview> =
        store.values
            .filter { !it.statDate.isBefore(fromDate) && !it.statDate.isAfter(toDate) }
            .sortedBy { it.statDate }

    override fun save(entry: StatsDailyOverview): StatsDailyOverview {
        store[entry.statDate] = entry
        return entry
    }

    override fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate) {
        store.keys.removeIf { !it.isBefore(fromDate) && !it.isAfter(toDate) }
    }

    override fun deleteAll() {
        store.clear()
    }
}

@Repository
@Profile("in-memory")
class InMemoryStatsDailyShopSalesRepository : StatsDailyShopSalesRepository {
    private val idGen = AtomicLong(1L)
    private val store = ConcurrentHashMap<String, StatsDailyShopSales>()

    private fun key(d: LocalDate, p: String, s: String) = "$d|$p|$s"

    override fun findByKey(
        statDate: LocalDate,
        salesPlatform: String,
        shopCode: String,
    ): StatsDailyShopSales? = store[key(statDate, salesPlatform, shopCode)]

    override fun findByDateRange(
        fromDate: LocalDate,
        toDate: LocalDate,
        salesPlatform: String?,
    ): List<StatsDailyShopSales> =
        store.values
            .filter {
                !it.statDate.isBefore(fromDate) &&
                    !it.statDate.isAfter(toDate) &&
                    (salesPlatform.isNullOrBlank() || it.salesPlatform.equals(salesPlatform, ignoreCase = true))
            }
            .sortedWith(compareBy({ it.statDate }, { it.salesPlatform }, { it.shopCode }))

    override fun save(entry: StatsDailyShopSales): StatsDailyShopSales {
        if (entry.id == null) entry.id = idGen.getAndIncrement()
        store[key(entry.statDate, entry.salesPlatform, entry.shopCode)] = entry
        return entry
    }

    override fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate) {
        store.entries.removeIf { !it.value.statDate.isBefore(fromDate) && !it.value.statDate.isAfter(toDate) }
    }

    override fun deleteAll() {
        store.clear()
    }
}

@Repository
@Profile("in-memory")
class InMemoryStatsDailySkuSalesRepository : StatsDailySkuSalesRepository {
    private val idGen = AtomicLong(1L)
    private val store = ConcurrentHashMap<String, StatsDailySkuSales>()

    private fun key(d: LocalDate, dim: SkuDimensionType, sku: String) = "$d|$dim|$sku"

    override fun findByKey(
        statDate: LocalDate,
        dimensionType: SkuDimensionType,
        skuKey: String,
    ): StatsDailySkuSales? = store[key(statDate, dimensionType, skuKey)]

    override fun findByDateRange(
        fromDate: LocalDate,
        toDate: LocalDate,
        dimensionType: SkuDimensionType,
    ): List<StatsDailySkuSales> =
        store.values
            .filter {
                it.dimensionType == dimensionType &&
                    !it.statDate.isBefore(fromDate) &&
                    !it.statDate.isAfter(toDate)
            }
            .sortedWith(compareBy({ it.statDate }, { it.skuKey }))

    override fun save(entry: StatsDailySkuSales): StatsDailySkuSales {
        if (entry.id == null) entry.id = idGen.getAndIncrement()
        store[key(entry.statDate, entry.dimensionType, entry.skuKey)] = entry
        return entry
    }

    override fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate) {
        store.entries.removeIf { !it.value.statDate.isBefore(fromDate) && !it.value.statDate.isAfter(toDate) }
    }

    override fun deleteAll() {
        store.clear()
    }
}

@Repository
@Profile("in-memory")
class InMemoryStatsInventoryValuationRepository : StatsInventoryValuationRepository {
    private val idGen = AtomicLong(1L)
    private val store = ConcurrentHashMap<String, StatsInventoryValuationSnapshot>()

    private fun key(wh: String, sku: String) = "$wh|$sku"

    override fun findByWarehouseAndSku(
        warehouseCode: String,
        skuCode: String,
    ): StatsInventoryValuationSnapshot? = store[key(warehouseCode, skuCode)]

    override fun findAll(warehouseCode: String?): List<StatsInventoryValuationSnapshot> =
        store.values
            .filter { warehouseCode.isNullOrBlank() || it.warehouseCode == warehouseCode }
            .sortedWith(compareBy({ it.warehouseCode }, { it.skuCode }))

    override fun saveIfNewer(incoming: StatsInventoryValuationSnapshot): StatsInventoryValuationSnapshot? {
        var updated: StatsInventoryValuationSnapshot? = null
        store.compute(key(incoming.warehouseCode, incoming.skuCode)) { _, existing ->
            if (existing == null || incoming.lastLedgerSeq > existing.lastLedgerSeq ||
                (incoming.lastLedgerSeq == existing.lastLedgerSeq && incoming.projectionEpoch >= existing.projectionEpoch)
            ) {
                if (incoming.id == null) incoming.id = existing?.id ?: idGen.getAndIncrement()
                updated = incoming
                incoming
            } else {
                existing
            }
        }
        return updated
    }

    override fun deleteAll() {
        store.clear()
    }
}
