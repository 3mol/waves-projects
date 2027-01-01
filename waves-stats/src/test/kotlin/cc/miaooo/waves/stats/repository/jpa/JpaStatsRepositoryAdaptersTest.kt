package cc.miaooo.waves.stats.repository.jpa

import cc.miaooo.waves.stats.entity.SkuDimensionType
import cc.miaooo.waves.stats.entity.StatsDailyOverview
import cc.miaooo.waves.stats.entity.StatsDailyShopSales
import cc.miaooo.waves.stats.entity.StatsDailySkuSales
import cc.miaooo.waves.stats.entity.StatsFactJournal
import cc.miaooo.waves.stats.entity.StatsInventoryValuationSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Optional

class JpaStatsRepositoryAdaptersTest {

    @Test
    fun `fact journal adapter checks idempotency before save and delegates queries`() {
        val jpa = mock(SpringStatsFactJournalJpaRepository::class.java)
        val adapter = JpaStatsFactJournalRepositoryAdapter(jpa)
        val d = LocalDate.of(2026, 12, 19)
        val entry = StatsFactJournal().apply { eventId = "e-1"; factSeq = 0; statDate = d }

        `when`(jpa.existsByEventIdAndFactSeq("e-1", 0)).thenReturn(true)
        assertNull(adapter.saveIfAbsent(entry))
        verify(jpa, never()).save(entry)

        `when`(jpa.existsByEventIdAndFactSeq("e-1", 0)).thenReturn(false)
        `when`(jpa.save(entry)).thenReturn(entry)
        `when`(jpa.count()).thenReturn(1L)
        `when`(jpa.findByStatDateBetweenOrderByStatDateAscIdAsc(d, d)).thenReturn(listOf(entry))
        `when`(jpa.findAllByOrderByStatDateAscIdAsc()).thenReturn(listOf(entry))

        assertNotNull(adapter.saveIfAbsent(entry))
        assertEquals(1L, adapter.count())
        assertEquals(1, adapter.findByDateRange(d, d).size)
        assertEquals(1, adapter.findAllOrdered().size)
    }

    @Test
    fun `overview, shop, and sku adapters delegate cleanly`() {
        val d = LocalDate.of(2026, 12, 19)

        val ovJpa = mock(SpringStatsDailyOverviewJpaRepository::class.java)
        val ovAdapter = JpaStatsDailyOverviewRepositoryAdapter(ovJpa)
        val ov = StatsDailyOverview().apply { statDate = d; orderCount = 1 }
        `when`(ovJpa.findByStatDateForUpdate(d)).thenReturn(ov)
        `when`(ovJpa.findByStatDateBetweenOrderByStatDateAsc(d, d)).thenReturn(listOf(ov))
        `when`(ovJpa.save(ov)).thenReturn(ov)
        assertEquals(1, ovAdapter.findByDate(d)?.orderCount)
        assertEquals(1, ovAdapter.findByDateRange(d, d).size)
        assertEquals(ov, ovAdapter.save(ov))
        ovAdapter.deleteByDateRange(d, d)
        verify(ovJpa).deleteByStatDateBetween(d, d)
        ovAdapter.deleteAll()
        verify(ovJpa).deleteAllRows()

        val shJpa = mock(SpringStatsDailyShopSalesJpaRepository::class.java)
        val shAdapter = JpaStatsDailyShopSalesRepositoryAdapter(shJpa)
        val sh = StatsDailyShopSales().apply { statDate = d; salesPlatform = "AMAZON"; shopCode = "S1" }
        `when`(shJpa.findByStatDateAndSalesPlatformAndShopCode(d, "AMAZON", "S1")).thenReturn(sh)
        `when`(shJpa.findByStatDateBetweenOrderByStatDateAscSalesPlatformAscShopCodeAsc(d, d)).thenReturn(listOf(sh))
        `when`(shJpa.findByStatDateBetweenAndSalesPlatformIgnoreCaseOrderByStatDateAscSalesPlatformAscShopCodeAsc(d, d, "AMAZON"))
            .thenReturn(listOf(sh))
        `when`(shJpa.save(sh)).thenReturn(sh)
        assertEquals(sh, shAdapter.findByKey(d, "AMAZON", "S1"))
        assertEquals(1, shAdapter.findByDateRange(d, d, null).size)
        assertEquals(1, shAdapter.findByDateRange(d, d, "AMAZON").size)
        assertEquals(sh, shAdapter.save(sh))
        shAdapter.deleteByDateRange(d, d)
        verify(shJpa).deleteByStatDateBetween(d, d)
        shAdapter.deleteAll()
        verify(shJpa).deleteAllRows()

        val skJpa = mock(SpringStatsDailySkuSalesJpaRepository::class.java)
        val skAdapter = JpaStatsDailySkuSalesRepositoryAdapter(skJpa)
        val sk = StatsDailySkuSales().apply { statDate = d; dimensionType = SkuDimensionType.SKU; skuKey = "SKU-1" }
        `when`(skJpa.findByStatDateAndDimensionTypeAndSkuKey(d, SkuDimensionType.SKU, "SKU-1")).thenReturn(sk)
        `when`(skJpa.findByStatDateBetweenAndDimensionTypeOrderByStatDateAscSkuKeyAsc(d, d, SkuDimensionType.SKU)).thenReturn(listOf(sk))
        `when`(skJpa.save(sk)).thenReturn(sk)
        assertEquals(sk, skAdapter.findByKey(d, SkuDimensionType.SKU, "SKU-1"))
        assertEquals(1, skAdapter.findByDateRange(d, d, SkuDimensionType.SKU).size)
        assertEquals(sk, skAdapter.save(sk))
        skAdapter.deleteByDateRange(d, d)
        verify(skJpa).deleteByStatDateBetween(d, d)
        skAdapter.deleteAll()
        verify(skJpa).deleteAllRows()
    }

    @Test
    fun `inventory valuation adapter enforces monotonic ledgerSeq`() {
        val jpa = mock(SpringStatsInventoryValuationJpaRepository::class.java)
        val adapter = JpaStatsInventoryValuationRepositoryAdapter(jpa)
        val existing = StatsInventoryValuationSnapshot().apply {
            warehouseCode = "WH-1"; skuCode = "SKU-1"; onHandQty = 10; lastLedgerSeq = 5L; projectionEpoch = 1L
        }
        val stale = StatsInventoryValuationSnapshot().apply {
            warehouseCode = "WH-1"; skuCode = "SKU-1"; onHandQty = 2; lastLedgerSeq = 3L; projectionEpoch = 1L
        }
        val newer = StatsInventoryValuationSnapshot().apply {
            warehouseCode = "WH-1"; skuCode = "SKU-1"; onHandQty = 12; totalCostBase = BigDecimal("120.00"); lastLedgerSeq = 6L; projectionEpoch = 1L
        }

        `when`(jpa.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")).thenReturn(existing)
        assertNull(adapter.saveIfNewer(stale))
        verify(jpa, never()).save(existing)

        `when`(jpa.save(existing)).thenReturn(existing)
        val updated = adapter.saveIfNewer(newer)
        assertNotNull(updated)
        assertEquals(12, updated?.onHandQty)
        assertEquals(6L, updated?.lastLedgerSeq)

        `when`(jpa.findAllByOrderByWarehouseCodeAscSkuCodeAsc()).thenReturn(listOf(existing))
        `when`(jpa.findByWarehouseCodeOrderBySkuCodeAsc("WH-1")).thenReturn(listOf(existing))
        assertEquals(1, adapter.findAll().size)
        assertEquals(1, adapter.findAll("WH-1").size)
        assertEquals(existing, adapter.findByWarehouseAndSku("WH-1", "SKU-1"))
        adapter.deleteAll()
        verify(jpa).deleteAllRows()
    }
}
