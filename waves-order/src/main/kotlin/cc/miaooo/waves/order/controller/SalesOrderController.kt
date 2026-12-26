package cc.miaooo.waves.order.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderResponse
import cc.miaooo.waves.order.security.OrderPermission
import cc.miaooo.waves.order.security.RequirePermission
import cc.miaooo.waves.order.service.SalesOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/sales-order")
class SalesOrderController(private val salesOrderService: SalesOrderService) {

    @RequirePermission(OrderPermission.SALES_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateSalesOrderRequest): ResponseDto<SalesOrderResponse> =
        ResponseDto.success(salesOrderService.create(request))

    @RequirePermission(OrderPermission.SALES_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> =
        ResponseDto.success(salesOrderService.stats())

    @RequirePermission(OrderPermission.SALES_READ)
    @GetMapping("/code/{salesOrderCode}")
    fun getByCode(@PathVariable salesOrderCode: String): ResponseDto<SalesOrderResponse> =
        ResponseDto.success(salesOrderService.getByCode(salesOrderCode))

    @RequirePermission(OrderPermission.SALES_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<SalesOrderStatus>?,
        @RequestParam(required = false) shopCode: String? = null,
    ): ResponseDto<PageResponse<SalesOrderResponse>> =
        ResponseDto.success(salesOrderService.list(PageRequest.of(page, size), statuses, shopCode))

    @RequirePermission(OrderPermission.SALES_CONFIRM)
    @PutMapping("/code/{salesOrderCode}/confirm")
    fun confirm(@PathVariable salesOrderCode: String): ResponseDto<SalesOrderResponse> =
        ResponseDto.success(salesOrderService.confirm(salesOrderCode))

    @RequirePermission(OrderPermission.SALES_WRITE)
    @PutMapping("/code/{salesOrderCode}/cancel")
    fun cancel(@PathVariable salesOrderCode: String): ResponseDto<SalesOrderResponse> =
        ResponseDto.success(salesOrderService.cancel(salesOrderCode))

    @RequirePermission(OrderPermission.SALES_WRITE)
    @PostMapping("/code/{salesOrderCode}/retry-match")
    fun retryMatch(@PathVariable salesOrderCode: String): ResponseDto<SalesOrderResponse> =
        ResponseDto.success(salesOrderService.retryMatch(salesOrderCode))
}
