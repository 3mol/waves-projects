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
    // 阶段 3 第 3 站多币种扩展：新字段只追加在末尾并带默认值，
    // 使旧版 JSON（缺这些字段）与既有位置参数调用方均保持兼容
    val currencyCode: String = "CNY",
    val exchangeRate: BigDecimal = BigDecimal.ONE,
    val amountBase: BigDecimal? = null,
    val taxAmount: BigDecimal = BigDecimal.ZERO,
)
