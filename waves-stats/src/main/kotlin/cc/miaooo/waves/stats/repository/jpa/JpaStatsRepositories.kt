package cc.miaooo.waves.stats.repository.jpa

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
import jakarta.persistence.LockModeType
import org.springframework.context.annotation.Profile
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.LocalDate

interface SpringStatsFactJournalJpaRepository : JpaRepository<StatsFactJournal, Long> {
    fun existsByEventIdAndFactSeq(eventId: String, factSeq: Int): Boolean
    fun findByStatDateBetweenOrderByStatDateAscIdAsc(
        fromDate: LocalDate,
        toDate: LocalDate,
    ): List<StatsFactJournal>

    fun findAllByOrderByStatDateAscIdAsc(): List<StatsFactJournal>
}

interface SpringStatsDailyOverviewJpaRepository : JpaRepository<StatsDailyOverview, LocalDate> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM StatsDailyOverview o WHERE o.statDate = :statDate")
    fun findByStatDateForUpdate(@Param("statDate") statDate: LocalDate): StatsDailyOverview?

    fun findByStatDateBetweenOrderByStatDateAsc(
        fromDate: LocalDate,
        toDate: LocalDate,
    ): List<StatsDailyOverview>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StatsDailyOverview o WHERE o.statDate BETWEEN :fromDate AND :toDate")
    fun deleteByStatDateBetween(fromDate: LocalDate, toDate: LocalDate)

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StatsDailyOverview")
    fun deleteAllRows()
}

interface SpringStatsDailyShopSalesJpaRepository : JpaRepository<StatsDailyShopSales, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findByStatDateAndSalesPlatformAndShopCode(
        statDate: LocalDate,
        salesPlatform: String,
        shopCode: String,
    ): StatsDailyShopSales?

    fun findByStatDateBetweenOrderByStatDateAscSalesPlatformAscShopCodeAsc(
        fromDate: LocalDate,
        toDate: LocalDate,
    ): List<StatsDailyShopSales>

    fun findByStatDateBetweenAndSalesPlatformIgnoreCaseOrderByStatDateAscSalesPlatformAscShopCodeAsc(
        fromDate: LocalDate,
        toDate: LocalDate,
        salesPlatform: String,
    ): List<StatsDailyShopSales>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StatsDailyShopSales s WHERE s.statDate BETWEEN :fromDate AND :toDate")
    fun deleteByStatDateBetween(fromDate: LocalDate, toDate: LocalDate)

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StatsDailyShopSales")
    fun deleteAllRows()
}

interface SpringStatsDailySkuSalesJpaRepository : JpaRepository<StatsDailySkuSales, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findByStatDateAndDimensionTypeAndSkuKey(
        statDate: LocalDate,
        dimensionType: SkuDimensionType,
        skuKey: String,
    ): StatsDailySkuSales?

    fun findByStatDateBetweenAndDimensionTypeOrderByStatDateAscSkuKeyAsc(
        fromDate: LocalDate,
        toDate: LocalDate,
        dimensionType: SkuDimensionType,
    ): List<StatsDailySkuSales>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StatsDailySkuSales s WHERE s.statDate BETWEEN :fromDate AND :toDate")
    fun deleteByStatDateBetween(fromDate: LocalDate, toDate: LocalDate)

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StatsDailySkuSales")
    fun deleteAllRows()
}

interface SpringStatsInventoryValuationJpaRepository : JpaRepository<StatsInventoryValuationSnapshot, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findByWarehouseCodeAndSkuCode(
        warehouseCode: String,
        skuCode: String,
    ): StatsInventoryValuationSnapshot?

    fun findAllByOrderByWarehouseCodeAscSkuCodeAsc(): List<StatsInventoryValuationSnapshot>

    fun findByWarehouseCodeOrderBySkuCodeAsc(warehouseCode: String): List<StatsInventoryValuationSnapshot>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM StatsInventoryValuationSnapshot")
    fun deleteAllRows()
}

@Repository
@Profile("db")
class JpaStatsFactJournalRepositoryAdapter(
    private val jpa: SpringStatsFactJournalJpaRepository,
) : StatsFactJournalRepository {
    override fun saveIfAbsent(entry: StatsFactJournal): StatsFactJournal? {
        if (jpa.existsByEventIdAndFactSeq(entry.eventId, entry.factSeq)) return null
        return jpa.save(entry)
    }

    override fun findByDateRange(fromDate: LocalDate, toDate: LocalDate): List<StatsFactJournal> =
        jpa.findByStatDateBetweenOrderByStatDateAscIdAsc(fromDate, toDate)

    override fun findAllOrdered(): List<StatsFactJournal> = jpa.findAllByOrderByStatDateAscIdAsc()

    override fun count(): Long = jpa.count()
}

@Repository
@Profile("db")
class JpaStatsDailyOverviewRepositoryAdapter(
    private val jpa: SpringStatsDailyOverviewJpaRepository,
) : StatsDailyOverviewRepository {
    override fun findByDate(statDate: LocalDate): StatsDailyOverview? = jpa.findByStatDateForUpdate(statDate)

    override fun findByDateRange(fromDate: LocalDate, toDate: LocalDate): List<StatsDailyOverview> =
        jpa.findByStatDateBetweenOrderByStatDateAsc(fromDate, toDate)

    override fun save(entry: StatsDailyOverview): StatsDailyOverview = jpa.save(entry)

    override fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate) {
        jpa.deleteByStatDateBetween(fromDate, toDate)
    }

    override fun deleteAll() {
        jpa.deleteAllRows()
    }
}

@Repository
@Profile("db")
class JpaStatsDailyShopSalesRepositoryAdapter(
    private val jpa: SpringStatsDailyShopSalesJpaRepository,
) : StatsDailyShopSalesRepository {
    override fun findByKey(
        statDate: LocalDate,
        salesPlatform: String,
        shopCode: String,
    ): StatsDailyShopSales? = jpa.findByStatDateAndSalesPlatformAndShopCode(statDate, salesPlatform, shopCode)

    override fun findByDateRange(
        fromDate: LocalDate,
        toDate: LocalDate,
        salesPlatform: String?,
    ): List<StatsDailyShopSales> =
        if (salesPlatform.isNullOrBlank()) {
            jpa.findByStatDateBetweenOrderByStatDateAscSalesPlatformAscShopCodeAsc(fromDate, toDate)
        } else {
            jpa.findByStatDateBetweenAndSalesPlatformIgnoreCaseOrderByStatDateAscSalesPlatformAscShopCodeAsc(
                fromDate,
                toDate,
                salesPlatform,
            )
        }

    override fun save(entry: StatsDailyShopSales): StatsDailyShopSales = jpa.save(entry)

    override fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate) {
        jpa.deleteByStatDateBetween(fromDate, toDate)
    }

    override fun deleteAll() {
        jpa.deleteAllRows()
    }
}

@Repository
@Profile("db")
class JpaStatsDailySkuSalesRepositoryAdapter(
    private val jpa: SpringStatsDailySkuSalesJpaRepository,
) : StatsDailySkuSalesRepository {
    override fun findByKey(
        statDate: LocalDate,
        dimensionType: SkuDimensionType,
        skuKey: String,
    ): StatsDailySkuSales? = jpa.findByStatDateAndDimensionTypeAndSkuKey(statDate, dimensionType, skuKey)

    override fun findByDateRange(
        fromDate: LocalDate,
        toDate: LocalDate,
        dimensionType: SkuDimensionType,
    ): List<StatsDailySkuSales> =
        jpa.findByStatDateBetweenAndDimensionTypeOrderByStatDateAscSkuKeyAsc(fromDate, toDate, dimensionType)

    override fun save(entry: StatsDailySkuSales): StatsDailySkuSales = jpa.save(entry)

    override fun deleteByDateRange(fromDate: LocalDate, toDate: LocalDate) {
        jpa.deleteByStatDateBetween(fromDate, toDate)
    }

    override fun deleteAll() {
        jpa.deleteAllRows()
    }
}

@Repository
@Profile("db")
class JpaStatsInventoryValuationRepositoryAdapter(
    private val jpa: SpringStatsInventoryValuationJpaRepository,
) : StatsInventoryValuationRepository {
    override fun findByWarehouseAndSku(
        warehouseCode: String,
        skuCode: String,
    ): StatsInventoryValuationSnapshot? = jpa.findByWarehouseCodeAndSkuCode(warehouseCode, skuCode)

    override fun findAll(warehouseCode: String?): List<StatsInventoryValuationSnapshot> =
        if (warehouseCode.isNullOrBlank()) {
            jpa.findAllByOrderByWarehouseCodeAscSkuCodeAsc()
        } else {
            jpa.findByWarehouseCodeOrderBySkuCodeAsc(warehouseCode)
        }

    override fun saveIfNewer(incoming: StatsInventoryValuationSnapshot): StatsInventoryValuationSnapshot? {
        val existing = jpa.findByWarehouseCodeAndSkuCode(incoming.warehouseCode, incoming.skuCode)
        if (existing != null) {
            val isNewer = incoming.lastLedgerSeq > existing.lastLedgerSeq ||
                (incoming.lastLedgerSeq == existing.lastLedgerSeq && incoming.projectionEpoch >= existing.projectionEpoch)
            if (!isNewer) return null
            existing.onHandQty = incoming.onHandQty
            existing.totalCostBase = incoming.totalCostBase
            existing.movingAvgUnitCost = incoming.movingAvgUnitCost
            existing.lastLedgerSeq = incoming.lastLedgerSeq
            existing.projectionEpoch = incoming.projectionEpoch
            existing.snapshotVersion = incoming.snapshotVersion
            existing.lastEventAt = incoming.lastEventAt
            existing.updatedAt = incoming.updatedAt
            return jpa.save(existing)
        }
        return jpa.save(incoming)
    }

    override fun deleteAll() {
        jpa.deleteAllRows()
    }
}
