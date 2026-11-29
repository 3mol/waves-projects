package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDateTime

@Entity
@Table(
    name = "settlement_item",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["item_code"]),
        // 来源幂等键（#81）：同一结算来源只允许一条明细，数据库层兜底并发重复消费（见 V2 迁移）
        UniqueConstraint(columnNames = ["source_type", "source_code"]),
    ],
)
class SettlementItem : BaseEntity() {

    @Column(name = "item_code", nullable = false)
    var itemCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var direction: SettlementDirection = SettlementDirection.PAYABLE

    @Enumerated(EnumType.STRING)
    @Column(name = "counterparty_type", nullable = false)
    var counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER

    @Column(name = "counterparty_code", nullable = false)
    var counterpartyCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false)
    var sourceType: SettlementSourceType = SettlementSourceType.PURCHASE_INBOUND

    @Column(name = "source_code", nullable = false)
    var sourceCode: String = ""

    @Column(nullable = false, precision = 19, scale = 4)
    var amount: BigDecimal = BigDecimal.ZERO

    @Column(precision = 19, scale = 4)
    var quantity: BigDecimal? = null

    @Column(name = "unit_price", precision = 19, scale = 4)
    var unitPrice: BigDecimal? = null

    @Column
    var remark: String? = null

    @Column(name = "settlement_order_code")
    var settlementOrderCode: String? = null

    @Column(name = "billed_at", nullable = false)
    var billedAt: LocalDateTime = LocalDateTime.now()
}
