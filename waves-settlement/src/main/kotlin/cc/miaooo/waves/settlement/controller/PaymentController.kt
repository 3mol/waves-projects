package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.settlement.dto.CreatePaymentRequest
import cc.miaooo.waves.settlement.dto.PaymentResponse
import cc.miaooo.waves.settlement.service.PaymentService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/payment")
class PaymentController(
    private val paymentService: PaymentService
) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreatePaymentRequest): ResponseDto<PaymentResponse> =
        ResponseDto.success(paymentService.create(request))

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<PaymentResponse>> =
        ResponseDto.success(paymentService.list(page, size))

    @GetMapping("/code/{paymentCode}")
    fun getByCode(@PathVariable paymentCode: String): ResponseDto<PaymentResponse> =
        ResponseDto.success(paymentService.getByCode(paymentCode))

    @GetMapping("/by-settlement/{settlementOrderCode}")
    fun bySettlement(@PathVariable settlementOrderCode: String): ResponseDto<List<PaymentResponse>> =
        ResponseDto.success(paymentService.listBySettlement(settlementOrderCode))
}
