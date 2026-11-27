package cc.miaooo.waves.order.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.order.dto.CreateFulfillmentOrderRequest
import cc.miaooo.waves.order.dto.FulfillmentOrderResponse
import cc.miaooo.waves.order.security.OrderPermission
import cc.miaooo.waves.order.security.RequirePermission
import cc.miaooo.waves.order.service.FulfillmentOrderService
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
@RequestMapping("/api/fulfillment-order")
class FulfillmentOrderController(private val fulfillmentOrderService: FulfillmentOrderService) {

    @RequirePermission(OrderPermission.FULFILLMENT_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateFulfillmentOrderRequest): ResponseDto<FulfillmentOrderResponse> =
        ResponseDto.success(fulfillmentOrderService.create(request))

    @RequirePermission(OrderPermission.FULFILLMENT_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> =
        ResponseDto.success(fulfillmentOrderService.stats())

    @RequirePermission(OrderPermission.FULFILLMENT_READ)
    @GetMapping("/code/{fulfillmentOrderCode}")
    fun getByCode(@PathVariable fulfillmentOrderCode: String): ResponseDto<FulfillmentOrderResponse> =
        ResponseDto.success(fulfillmentOrderService.getByCode(fulfillmentOrderCode))

    @RequirePermission(OrderPermission.FULFILLMENT_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<FulfillmentStatus>?,
    ): ResponseDto<PageResponse<FulfillmentOrderResponse>> =
        ResponseDto.success(fulfillmentOrderService.list(PageRequest.of(page, size), statuses))

    @RequirePermission(OrderPermission.FULFILLMENT_READ)
    @GetMapping("/by-order/{salesOrderCode}")
    fun listBySalesOrder(@PathVariable salesOrderCode: String): ResponseDto<List<FulfillmentOrderResponse>> =
        ResponseDto.success(fulfillmentOrderService.findBySalesOrderCode(salesOrderCode).map { fulfillmentOrderService.toResponse(it) })

    @RequirePermission(OrderPermission.FULFILLMENT_WRITE)
    @PutMapping("/code/{fulfillmentOrderCode}/pick")
    fun pick(@PathVariable fulfillmentOrderCode: String): ResponseDto<FulfillmentOrderResponse> =
        ResponseDto.success(fulfillmentOrderService.pick(fulfillmentOrderCode))

    @RequirePermission(OrderPermission.FULFILLMENT_WRITE)
    @PutMapping("/code/{fulfillmentOrderCode}/cancel")
    fun cancel(@PathVariable fulfillmentOrderCode: String): ResponseDto<FulfillmentOrderResponse> =
        ResponseDto.success(fulfillmentOrderService.cancel(fulfillmentOrderCode))
}
