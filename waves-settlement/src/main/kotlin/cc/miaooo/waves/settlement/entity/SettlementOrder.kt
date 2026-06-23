package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

class SettlementOrder : BaseEntity() {
    var settlementOrderCode: String = ""
    var direction: SettlementDirection = SettlementDirection.PAYABLE
    var counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER
    var counterpartyCode: String = ""
    var counterpartyName: String = ""
    var periodStart: LocalDate = LocalDate.now()
    var periodEnd: LocalDate = LocalDate.now()
    var totalAmount: BigDecimal = BigDecimal.ZERO
    var paidAmount: BigDecimal = BigDecimal.ZERO
    var status: SettlementOrderStatus = SettlementOrderStatus.DRAFT
    var items: MutableList<SettlementItem> = mutableListOf()
    var payments: MutableList<Payment> = mutableListOf()
    var remark: String? = null
    var confirmedAt: LocalDateTime? = null
    var reconciledAt: LocalDateTime? = null
    var closedAt: LocalDateTime? = null
}
