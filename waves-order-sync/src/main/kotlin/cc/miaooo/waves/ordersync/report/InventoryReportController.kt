package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.report.dto.InventoryReportRecordResponse
import cc.miaooo.waves.ordersync.report.dto.InventoryReportStateResponse
import cc.miaooo.waves.ordersync.report.dto.MockPlatformStockResponse
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.security.RequirePermission
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/sync/inventory-reports")
class InventoryReportController(
    private val inventoryReportService: InventoryReportService,
) {

    @RequirePermission(OrderSyncPermission.INVENTORY_REPORT_READ)
    @GetMapping("/states")
    fun listStates(
        @RequestParam(required = false) shopCode: String?,
        @RequestParam(required = false) platformSku: String?,
        @RequestParam(required = false) salesPlatform: SalesPlatform?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryReportStateResponse>> =
        ResponseDto.success(
            inventoryReportService.listStates(
                shopCode = shopCode,
                platformSku = platformSku,
                salesPlatform = salesPlatform,
                pageable = PageRequest.of(page, size),
            ),
        )

    @RequirePermission(OrderSyncPermission.INVENTORY_REPORT_READ)
    @GetMapping("/records")
    fun listRecords(
        @RequestParam(required = false) shopCode: String?,
        @RequestParam(required = false) platformSku: String?,
        @RequestParam(required = false) status: InventoryReportStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryReportRecordResponse>> =
        ResponseDto.success(
            inventoryReportService.listRecords(
                shopCode = shopCode,
                platformSku = platformSku,
                status = status,
                pageable = PageRequest.of(page, size),
            ),
        )

    @RequirePermission(OrderSyncPermission.INVENTORY_REPORT_READ)
    @GetMapping("/mock-platform-stock")
    fun listMockPlatformStocks(
        @RequestParam(required = false) shopCode: String?,
        @RequestParam(required = false) platformSku: String?,
    ): ResponseDto<List<MockPlatformStockResponse>> =
        ResponseDto.success(
            inventoryReportService.listMockPlatformStocks(
                shopCode = shopCode,
                platformSku = platformSku,
            ),
        )
}
