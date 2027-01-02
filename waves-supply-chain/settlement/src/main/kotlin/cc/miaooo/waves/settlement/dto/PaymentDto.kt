package cc.miaooo.waves.settlement.dto

import cc.miaooo.waves.common.enum.PaymentChannel
import cc.miaooo.waves.common.enum.PaymentDirection
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreatePaymentRequest(
    @field:NotBlank val paymentCode: String,
    @field:NotBlank val settlementOrderCode: String,
    @field:NotNull val direction: PaymentDirection,
    @field:NotNull @field:Positive val amount: BigDecimal,
    @field:NotNull val paidAt: LocalDateTime,
    @field:NotNull val channel: PaymentChannel,
    val voucherNo: String? = null,
    val remark: String? = null,
    val exchangeRate: BigDecimal? = null,
)

data class PaymentResponse(
    val id: Long? = null,
    val paymentCode: String = "",
    val settlementOrderCode: String = "",
    val direction: PaymentDirection = PaymentDirection.PAYMENT,
    val amount: BigDecimal = BigDecimal.ZERO,
    val paidAt: LocalDateTime = LocalDateTime.now(),
    val channel: PaymentChannel = PaymentChannel.BANK_TRANSFER,
    val voucherNo: String? = null,
    val remark: String? = null,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val currencyCode: String = "CNY",
    val exchangeRate: BigDecimal = BigDecimal.ONE,
    val amountBase: BigDecimal = BigDecimal.ZERO,
    val fxGainLossBase: BigDecimal = BigDecimal.ZERO,
    val updatedAt: LocalDateTime = createdAt,
)
