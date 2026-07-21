package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.purchase.dto.CreateReceiveOrderRequest
import cc.miaooo.waves.purchase.dto.ReceiveOrderResponse
import cc.miaooo.waves.purchase.service.ReceiveOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/receive-order")
class ReceiveOrderController(private val receiveOrderService: ReceiveOrderService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateReceiveOrderRequest): ResponseDto<ReceiveOrderResponse> {
        return ResponseDto.success(receiveOrderService.create(request))
    }

    @GetMapping("/code/{receiveOrderCode}")
    fun getByCode(@PathVariable receiveOrderCode: String): ResponseDto<ReceiveOrderResponse> {
        return ResponseDto.success(receiveOrderService.getByCode(receiveOrderCode))
    }

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<ReceiveOrderResponse>> {
        return ResponseDto.success(receiveOrderService.list(PageRequest.of(page, size)))
    }

    @PutMapping("/code/{receiveOrderCode}/confirm")
    fun confirm(@PathVariable receiveOrderCode: String): ResponseDto<ReceiveOrderResponse> {
        return ResponseDto.success(receiveOrderService.confirm(receiveOrderCode))
    }
}
