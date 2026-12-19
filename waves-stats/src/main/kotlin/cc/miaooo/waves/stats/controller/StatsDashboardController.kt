package cc.miaooo.waves.stats.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.stats.dto.StatsFulfillmentResponse
import cc.miaooo.waves.stats.dto.StatsInventoryValuationResponse
import cc.miaooo.waves.stats.dto.StatsOverviewResponse
import cc.miaooo.waves.stats.dto.StatsShopsResponse
import cc.miaooo.waves.stats.dto.StatsTopSkusResponse
import cc.miaooo.waves.stats.dto.StatsTrendsResponse
import cc.miaooo.waves.stats.security.RequirePermission
import cc.miaooo.waves.stats.security.StatsPermission
import cc.miaooo.waves.stats.service.StatsQueryService
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

@RestController
@RequestMapping("/api/stats")
class StatsDashboardController(
    private val statsQueryService: StatsQueryService,
) {

    @GetMapping("/overview")
    @RequirePermission(StatsPermission.DASHBOARD_READ)
    fun overview(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
    ): ResponseDto<StatsOverviewResponse> = ResponseDto.success(statsQueryService.getOverview(from, to))

    @GetMapping("/trends")
    @RequirePermission(StatsPermission.DASHBOARD_READ)
    fun trends(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
    ): ResponseDto<StatsTrendsResponse> = ResponseDto.success(statsQueryService.getTrends(from, to))

    @GetMapping("/shops")
    @RequirePermission(StatsPermission.DASHBOARD_READ)
    fun shops(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(required = false) salesPlatform: String?,
    ): ResponseDto<StatsShopsResponse> =
        ResponseDto.success(statsQueryService.getShops(from, to, salesPlatform))

    @GetMapping("/skus/top")
    @RequirePermission(StatsPermission.DASHBOARD_READ)
    fun topSkus(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(defaultValue = "PLATFORM_SKU") dimension: String,
        @RequestParam(defaultValue = "revenue") sort: String,
        @RequestParam(defaultValue = "20") limit: Int,
    ): ResponseDto<StatsTopSkusResponse> =
        ResponseDto.success(statsQueryService.getTopSkus(from, to, dimension, sort, limit))

    @GetMapping("/inventory-valuation")
    @RequirePermission(StatsPermission.DASHBOARD_READ)
    fun inventoryValuation(
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<StatsInventoryValuationResponse> =
        ResponseDto.success(statsQueryService.getInventoryValuation(warehouseCode, page, size))

    @GetMapping("/fulfillment")
    @RequirePermission(StatsPermission.DASHBOARD_READ)
    fun fulfillment(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
    ): ResponseDto<StatsFulfillmentResponse> =
        ResponseDto.success(statsQueryService.getFulfillment(from, to))
}
