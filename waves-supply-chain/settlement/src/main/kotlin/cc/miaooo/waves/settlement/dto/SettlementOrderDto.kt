package cc.miaooo.waves.settlement.dto

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

data class CreateSettlementOrderRequest(
    @field:NotBlank val settlementOrderCode: String,
    @field:NotNull val direction: SettlementDirection,
    @field:NotNull val counterpartyType: CounterpartyType,
    @field:NotBlank val counterpartyCode: String,
    val counterpartyName: String = "",
    @field:NotNull val periodStart: LocalDate,
    @field:NotNull val periodEnd: LocalDate,
    val remark: String? = null,
    val currencyCode: String = "CNY",
    val itemCodes: List<String>? = null,
)

data class SettlementOrderResponse(
    val id: Long? = null,
    val settlementOrderCode: String = "",
    val direction: SettlementDirection = SettlementDirection.PAYABLE,
    val counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER,
    val counterpartyCode: String = "",
    val counterpartyName: String = "",
    val periodStart: LocalDate = LocalDate.now(),
    val periodEnd: LocalDate = LocalDate.now(),
    val totalAmount: BigDecimal = BigDecimal.ZERO,
    val paidAmount: BigDecimal = BigDecimal.ZERO,
    val status: SettlementOrderStatus = SettlementOrderStatus.DRAFT,
    val items: List<SettlementItemResponse> = emptyList(),
    val payments: List<PaymentResponse> = emptyList(),
    val remark: String? = null,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val confirmedAt: LocalDateTime? = null,
    val reconciledAt: LocalDateTime? = null,
    val closedAt: LocalDateTime? = null,
    val currencyCode: String = "CNY",
    val exchangeRate: BigDecimal = BigDecimal.ONE,
    val totalAmountBase: BigDecimal = BigDecimal.ZERO,
    val paidAmountBase: BigDecimal = BigDecimal.ZERO,
    val fxGainLossBase: BigDecimal = BigDecimal.ZERO,
    val dueDate: LocalDate? = null,
    val creditTermCode: String? = null,
    val updatedAt: LocalDateTime = createdAt,
)
