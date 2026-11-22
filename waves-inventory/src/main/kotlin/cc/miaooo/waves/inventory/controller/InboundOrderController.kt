package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.inventory.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.dto.InboundOrderResponse
import cc.miaooo.waves.inventory.service.InboundOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/inbound-order")
class InboundOrderController(private val inboundOrderService: InboundOrderService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateInboundOrderRequest): ResponseDto<InboundOrderResponse> {
        return ResponseDto.success(inboundOrderService.create(request))
    }

    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> {
        return ResponseDto.success(inboundOrderService.stats())
    }

    @GetMapping("/code/{inboundOrderCode}")
    fun getByCode(@PathVariable inboundOrderCode: String): ResponseDto<InboundOrderResponse> {
        return ResponseDto.success(inboundOrderService.getByCode(inboundOrderCode))
    }

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<InboundOrderStatus>?,
    ): ResponseDto<PageResponse<InboundOrderResponse>> {
        return ResponseDto.success(inboundOrderService.list(PageRequest.of(page, size), statuses))
    }

    @PutMapping("/code/{inboundOrderCode}/confirm")
    fun confirm(@PathVariable inboundOrderCode: String): ResponseDto<InboundOrderResponse> {
        return ResponseDto.success(inboundOrderService.confirm(inboundOrderCode))
    }
}
