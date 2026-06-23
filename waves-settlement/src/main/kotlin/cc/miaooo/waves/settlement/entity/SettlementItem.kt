package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import java.math.BigDecimal
import java.time.LocalDateTime

class SettlementItem : BaseEntity() {
    var itemCode: String = ""
    var direction: SettlementDirection = SettlementDirection.PAYABLE
    var counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER
    var counterpartyCode: String = ""
    var sourceType: SettlementSourceType = SettlementSourceType.PURCHASE_INBOUND
    var sourceCode: String = ""
    var amount: BigDecimal = BigDecimal.ZERO
    var quantity: BigDecimal? = null
    var unitPrice: BigDecimal? = null
    var remark: String? = null
    var settlementOrderCode: String? = null
    var billedAt: LocalDateTime = LocalDateTime.now()
}
