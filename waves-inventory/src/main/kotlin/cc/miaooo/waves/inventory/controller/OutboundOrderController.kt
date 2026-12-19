package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.inventory.dto.ConfirmPartialRequest
import cc.miaooo.waves.inventory.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.dto.OutboundOrderResponse
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.OutboundOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/outbound-order")
class OutboundOrderController(private val outboundOrderService: OutboundOrderService) {

    @RequirePermission(InventoryPermission.OUTBOUND_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateOutboundOrderRequest): ResponseDto<OutboundOrderResponse> {
        return ResponseDto.success(outboundOrderService.create(request))
    }

    @RequirePermission(InventoryPermission.OUTBOUND_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> {
        return ResponseDto.success(outboundOrderService.stats())
    }

    @RequirePermission(InventoryPermission.OUTBOUND_READ)
    @GetMapping("/code/{outboundOrderCode}")
    fun getByCode(@PathVariable outboundOrderCode: String): ResponseDto<OutboundOrderResponse> {
        return ResponseDto.success(outboundOrderService.getByCode(outboundOrderCode))
    }

    @RequirePermission(InventoryPermission.OUTBOUND_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<OutboundOrderStatus>?,
    ): ResponseDto<PageResponse<OutboundOrderResponse>> {
        return ResponseDto.success(outboundOrderService.list(PageRequest.of(page, size), statuses))
    }

    @RequirePermission(InventoryPermission.OUTBOUND_CONFIRM)
    @PutMapping("/code/{outboundOrderCode}/confirm")
    fun confirm(@PathVariable outboundOrderCode: String): ResponseDto<OutboundOrderResponse> {
        return ResponseDto.success(outboundOrderService.confirm(outboundOrderCode))
    }

    @RequirePermission(InventoryPermission.OUTBOUND_CONFIRM)
    @PutMapping("/code/{outboundOrderCode}/confirm-partial")
    fun confirmPartial(
        @PathVariable outboundOrderCode: String,
        @Valid @RequestBody request: ConfirmPartialRequest
    ): ResponseDto<OutboundOrderResponse> {
        return ResponseDto.success(
            outboundOrderService.confirmPartial(
                outboundOrderCode,
                request.items,
                request.shipmentCode,
                request.destinationWarehouseCode,
            ),
        )
    }

    @RequirePermission(InventoryPermission.OUTBOUND_WRITE)
    @PutMapping("/code/{outboundOrderCode}/cancel")
    fun cancel(@PathVariable outboundOrderCode: String): ResponseDto<OutboundOrderResponse> {
        return ResponseDto.success(outboundOrderService.cancel(outboundOrderCode))
    }
}
