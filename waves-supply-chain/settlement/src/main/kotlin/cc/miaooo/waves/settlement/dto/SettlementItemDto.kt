package cc.miaooo.waves.settlement.dto

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.PositiveOrZero
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateSettlementItemRequest(
    @field:NotBlank val itemCode: String,
    @field:NotNull val direction: SettlementDirection,
    @field:NotNull val counterpartyType: CounterpartyType,
    @field:NotBlank val counterpartyCode: String,
    @field:NotNull val sourceType: SettlementSourceType,
    @field:NotBlank val sourceCode: String,
    @field:NotNull val amount: BigDecimal,
    val quantity: BigDecimal? = null,
    val unitPrice: BigDecimal? = null,
    val remark: String? = null,
    val currencyCode: String = "CNY",
    val exchangeRate: BigDecimal = BigDecimal.ONE,
    val amountBase: BigDecimal? = null,
    val taxAmount: BigDecimal = BigDecimal.ZERO,
    val skuCode: String? = null,
)

data class SettlementItemResponse(
    val id: Long? = null,
    val itemCode: String = "",
    val direction: SettlementDirection = SettlementDirection.PAYABLE,
    val counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER,
    val counterpartyCode: String = "",
    val sourceType: SettlementSourceType = SettlementSourceType.PURCHASE_INBOUND,
    val sourceCode: String = "",
    val amount: BigDecimal = BigDecimal.ZERO,
    val quantity: BigDecimal? = null,
    val unitPrice: BigDecimal? = null,
    val remark: String? = null,
    val settlementOrderCode: String? = null,
    val billedAt: LocalDateTime = LocalDateTime.now(),
    val currencyCode: String = "CNY",
    val exchangeRate: BigDecimal = BigDecimal.ONE,
    val amountBase: BigDecimal = BigDecimal.ZERO,
    val taxAmount: BigDecimal = BigDecimal.ZERO,
    val skuCode: String? = null,
    val createdAt: LocalDateTime = billedAt,
    val updatedAt: LocalDateTime = billedAt,
)
