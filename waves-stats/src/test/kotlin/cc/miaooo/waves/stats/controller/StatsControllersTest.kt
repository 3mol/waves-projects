package cc.miaooo.waves.stats.controller

import cc.miaooo.waves.stats.dto.StatsFulfillmentResponse
import cc.miaooo.waves.stats.dto.StatsInventoryValuationResponse
import cc.miaooo.waves.stats.dto.StatsOverviewPreviousPeriod
import cc.miaooo.waves.stats.dto.StatsOverviewResponse
import cc.miaooo.waves.stats.dto.StatsRebuildRequest
import cc.miaooo.waves.stats.dto.StatsShopsResponse
import cc.miaooo.waves.stats.dto.StatsTopSkusResponse
import cc.miaooo.waves.stats.dto.StatsTrendsResponse
import cc.miaooo.waves.stats.projection.StatsRebuildResult
import cc.miaooo.waves.stats.projection.StatsRebuildService
import cc.miaooo.waves.stats.security.RequirePermission
import cc.miaooo.waves.stats.security.StatsPermission
import cc.miaooo.waves.stats.service.StatsQueryService
import cc.miaooo.waves.common.dto.PageResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.math.BigDecimal
import java.time.LocalDate

class StatsControllersTest {

    private val d = LocalDate.of(2026, 12, 19)

    @Test
    fun `dashboard controller endpoints delegate and enforce DASHBOARD_READ permission`() {
        val queryService = mock(StatsQueryService::class.java)
        val controller = StatsDashboardController(queryService)

        val ov = StatsOverviewResponse(
            d, d, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO,
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0,
            StatsOverviewPreviousPeriod(d, d, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, 0),
        )
        val tr = StatsTrendsResponse(d, d, emptyList())
        val sh = StatsShopsResponse(d, d, null, BigDecimal.ZERO, 0, 0, emptyList())
        val sk = StatsTopSkusResponse(d, d, "PLATFORM_SKU", "revenue", 20, emptyList())
        val inv = StatsInventoryValuationResponse(null, 0, BigDecimal.ZERO, 0, emptyList(), PageResponse(emptyList(), 0, 0, 20))
        val ful = StatsFulfillmentResponse(d, d, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)

        `when`(queryService.getOverview(d, d)).thenReturn(ov)
        `when`(queryService.getTrends(d, d)).thenReturn(tr)
        `when`(queryService.getShops(d, d, "AMAZON")).thenReturn(sh)
        `when`(queryService.getTopSkus(d, d, "SKU", "cogs", 10)).thenReturn(sk)
        `when`(queryService.getInventoryValuation("WH-1", 0, 20)).thenReturn(inv)
        `when`(queryService.getFulfillment(d, d)).thenReturn(ful)

        assertEquals(200, controller.overview(d, d).code)
        assertEquals(200, controller.trends(d, d).code)
        assertEquals(200, controller.shops(d, d, "AMAZON").code)
        assertEquals(200, controller.topSkus(d, d, "SKU", "cogs", 10).code)
        assertEquals(200, controller.inventoryValuation("WH-1", 0, 20).code)
        assertEquals(200, controller.fulfillment(d, d).code)

        val readMethods = listOf("overview", "trends", "shops", "topSkus", "inventoryValuation", "fulfillment")
        for (name in readMethods) {
            val method = StatsDashboardController::class.java.declaredMethods.first { it.name == name }
            val ann = method.getAnnotation(RequirePermission::class.java)
            assertTrue(ann != null && ann.value.contains(StatsPermission.DASHBOARD_READ), "Missing DASHBOARD_READ on $name")
        }
    }

    @Test
    fun `admin controller rebuild enforces ADMIN_WRITE and handles optional body`() {
        val rebuildService = mock(StatsRebuildService::class.java)
        val controller = StatsAdminController(rebuildService)

        val fullRes = StatsRebuildResult(null, null, true, 12, 5L)
        val rangeRes = StatsRebuildResult(d, d, false, 3, 2L)
        `when`(rebuildService.rebuild(null, null)).thenReturn(fullRes)
        `when`(rebuildService.rebuild(d, d)).thenReturn(rangeRes)

        assertEquals(fullRes, controller.rebuild(null).data)
        assertEquals(rangeRes, controller.rebuild(StatsRebuildRequest(d, d)).data)

        val method = StatsAdminController::class.java.declaredMethods.first { it.name == "rebuild" }
        val ann = method.getAnnotation(RequirePermission::class.java)
        assertTrue(ann != null && ann.value.contains(StatsPermission.ADMIN_WRITE))
    }
}
