package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.inventory.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.dto.InboundOrderResponse
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.InboundOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/inbound-order")
class InboundOrderController(private val inboundOrderService: InboundOrderService) {

    @RequirePermission(InventoryPermission.INBOUND_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateInboundOrderRequest): ResponseDto<InboundOrderResponse> {
        return ResponseDto.success(inboundOrderService.create(request))
    }

    @RequirePermission(InventoryPermission.INBOUND_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> {
        return ResponseDto.success(inboundOrderService.stats())
    }

    @RequirePermission(InventoryPermission.INBOUND_READ)
    @GetMapping("/code/{inboundOrderCode}")
    fun getByCode(@PathVariable inboundOrderCode: String): ResponseDto<InboundOrderResponse> {
        return ResponseDto.success(inboundOrderService.getByCode(inboundOrderCode))
    }

    @RequirePermission(InventoryPermission.INBOUND_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<InboundOrderStatus>?,
    ): ResponseDto<PageResponse<InboundOrderResponse>> {
        return ResponseDto.success(inboundOrderService.list(PageRequest.of(page, size), statuses))
    }

    @RequirePermission(InventoryPermission.INBOUND_CONFIRM)
    @PutMapping("/code/{inboundOrderCode}/confirm")
    fun confirm(@PathVariable inboundOrderCode: String): ResponseDto<InboundOrderResponse> {
        return ResponseDto.success(inboundOrderService.confirm(inboundOrderCode))
    }
}
