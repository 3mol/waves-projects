package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import java.math.BigDecimal

data class SettlementItemPayload(
    val itemCode: String,
    val direction: SettlementDirection,
    val counterpartyType: CounterpartyType,
    val counterpartyCode: String,
    val sourceType: SettlementSourceType,
    val sourceCode: String,
    val amount: BigDecimal,
    val quantity: BigDecimal? = null,
    val unitPrice: BigDecimal? = null,
    val remark: String? = null,
)
