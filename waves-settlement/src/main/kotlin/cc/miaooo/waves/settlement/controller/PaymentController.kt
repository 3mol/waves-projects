package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.settlement.dto.CreatePaymentRequest
import cc.miaooo.waves.settlement.dto.PaymentResponse
import cc.miaooo.waves.settlement.security.RequirePermission
import cc.miaooo.waves.settlement.security.SettlementPermission
import cc.miaooo.waves.settlement.service.PaymentService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/payment")
class PaymentController(
    private val paymentService: PaymentService
) {

    @RequirePermission(SettlementPermission.PAYMENT_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreatePaymentRequest): ResponseDto<PaymentResponse> =
        ResponseDto.success(paymentService.create(request))

    @RequirePermission(SettlementPermission.PAYMENT_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<PaymentResponse>> =
        ResponseDto.success(paymentService.list(page, size))

    @RequirePermission(SettlementPermission.PAYMENT_READ)
    @GetMapping("/code/{paymentCode}")
    fun getByCode(@PathVariable paymentCode: String): ResponseDto<PaymentResponse> =
        ResponseDto.success(paymentService.getByCode(paymentCode))

    @RequirePermission(SettlementPermission.PAYMENT_READ)
    @GetMapping("/by-settlement/{settlementOrderCode}")
    fun bySettlement(@PathVariable settlementOrderCode: String): ResponseDto<List<PaymentResponse>> =
        ResponseDto.success(paymentService.listBySettlement(settlementOrderCode))
}
