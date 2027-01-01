package cc.miaooo.waves.stats.repository.jpa

import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.entity.StatsDailyShopSales
import cc.miaooo.waves.stats.entity.StatsDailySkuSales
import cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

@DataJpaTest(
    properties = [
        "spring.profiles.active=jpa-test",
        "spring.datasource.url=jdbc:h2:mem:stats-locking;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
    ],
)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class JpaStatsRepositoriesLockingTest {

    @Autowired
    private lateinit var overviewJpa: SpringStatsDailyOverviewJpaRepository

    @Autowired
    private lateinit var shopJpa: SpringStatsDailyShopSalesJpaRepository

    @Autowired
    private lateinit var skuJpa: SpringStatsDailySkuSalesJpaRepository

    @Autowired
    private lateinit var inventoryJpa: SpringStatsInventoryValuationJpaRepository

    @Test
    fun `all 4 pessimistic write lock queries execute cleanly on Hibernate 6`() {
        val today = LocalDate.of(2027, 1, 1)
        val now = LocalDateTime.of(2027, 1, 1, 8, 14)

        val ovAdapter = JpaStatsDailyOverviewRepositoryAdapter(overviewJpa)
        ovAdapter.save(StatsDailyOverview().apply { statDate = today; receivableBase = BigDecimal("2000.0000") })
        val lockedOv = ovAdapter.findByDate(today)
        assertNotNull(lockedOv)
        assertEquals(0, BigDecimal("2000.0000").compareTo(lockedOv!!.receivableBase))

        val shopAdapter = JpaStatsDailyShopSalesRepositoryAdapter(shopJpa)
        shopAdapter.save(StatsDailyShopSales().apply { statDate = today; salesPlatform = "AMAZON"; shopCode = "SHOP-1" })
        assertNotNull(shopAdapter.findByKey(today, "AMAZON", "SHOP-1"))

        val skuAdapter = JpaStatsDailySkuSalesRepositoryAdapter(skuJpa)
        skuAdapter.save(StatsDailySkuSales().apply { statDate = today; dimensionType = SkuDimensionType.SKU; skuKey = "SKU-1" })
        assertNotNull(skuAdapter.findByKey(today, SkuDimensionType.SKU, "SKU-1"))

        val invAdapter = JpaStatsInventoryValuationRepositoryAdapter(inventoryJpa)
        val saved = invAdapter.saveIfNewer(
            StatsInventoryValuationSnapshot().apply {
                warehouseCode = "WH-1"
                skuCode = "SKU-1"
                onHandQty = 10
                totalCostBase = BigDecimal("400.0000")
                movingAvgUnitCost = BigDecimal("40.000000")
                lastLedgerSeq = 1L
                projectionEpoch = 1L
                snapshotVersion = 1L
                lastEventAt = now
            },
        )
        assertNotNull(saved)
        assertEquals(10, invAdapter.findByWarehouseAndSku("WH-1", "SKU-1")?.onHandQty)
    }
}
