package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

@Entity
@Table(
    name = "settlement_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["settlement_order_code"])],
)
class SettlementOrder : BaseEntity() {

    @Column(name = "settlement_order_code", nullable = false)
    var settlementOrderCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var direction: SettlementDirection = SettlementDirection.PAYABLE

    @Enumerated(EnumType.STRING)
    @Column(name = "counterparty_type", nullable = false)
    var counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER

    @Column(name = "counterparty_code", nullable = false)
    var counterpartyCode: String = ""

    @Column(name = "counterparty_name", nullable = false)
    var counterpartyName: String = ""

    @Column(name = "period_start", nullable = false)
    var periodStart: LocalDate = LocalDate.now()

    @Column(name = "period_end", nullable = false)
    var periodEnd: LocalDate = LocalDate.now()

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    var totalAmount: BigDecimal = BigDecimal.ZERO

    @Column(name = "paid_amount", nullable = false, precision = 19, scale = 4)
    var paidAmount: BigDecimal = BigDecimal.ZERO

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: SettlementOrderStatus = SettlementOrderStatus.DRAFT

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = false)
    @JoinColumn(name = "settlement_order_id")
    var items: MutableList<SettlementItem> = mutableListOf()

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = false)
    @JoinColumn(name = "settlement_order_id")
    var payments: MutableList<Payment> = mutableListOf()

    @Column
    var remark: String? = null

    @Column(name = "confirmed_at")
    var confirmedAt: LocalDateTime? = null

    @Column(name = "reconciled_at")
    var reconciledAt: LocalDateTime? = null

    @Column(name = "closed_at")
    var closedAt: LocalDateTime? = null

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 6)
    var exchangeRate: BigDecimal = BigDecimal.ONE

    @Column(name = "total_amount_base", nullable = false, precision = 19, scale = 4)
    var totalAmountBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "paid_amount_base", nullable = false, precision = 19, scale = 4)
    var paidAmountBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "fx_gain_loss_base", nullable = false, precision = 19, scale = 4)
    var fxGainLossBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "due_date")
    var dueDate: LocalDate? = null

    @Column(name = "credit_term_code", length = 64)
    var creditTermCode: String? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0
}
