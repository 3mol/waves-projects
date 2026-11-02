package cc.miaooo.waves.settlement.client.dto

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateSettlementItemRequest(
    val itemCode: String,
    val direction: SettlementDirection,
    val counterpartyType: CounterpartyType,
    val counterpartyCode: String,
    val sourceType: SettlementSourceType,
    val sourceCode: String,
    val amount: BigDecimal,
    val quantity: BigDecimal? = null,
    val unitPrice: BigDecimal? = null,
    val remark: String? = null
)

data class SettlementItemClientResponse(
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
    val billedAt: LocalDateTime = LocalDateTime.now()
)
