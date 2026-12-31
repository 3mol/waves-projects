package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.enum.SettlementDirection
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

/**
 * 对账单主表。
 */
@Entity
@Table(
    name = "reconciliation_statement",
    uniqueConstraints = [UniqueConstraint(columnNames = ["statement_code"])],
)
class ReconciliationStatement : BaseEntity() {

    @Column(name = "statement_code", nullable = false, length = 64)
    var statementCode: String = ""

    @Column(name = "settlement_order_code", nullable = false, length = 64)
    var settlementOrderCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 32)
    var direction: SettlementDirection = SettlementDirection.PAYABLE

    @Enumerated(EnumType.STRING)
    @Column(name = "counterparty_type", nullable = false, length = 32)
    var counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER

    @Column(name = "counterparty_code", nullable = false, length = 64)
    var counterpartyCode: String = ""

    @Column(name = "counterparty_name", nullable = false, length = 255)
    var counterpartyName: String = ""

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @Column(name = "period_start", nullable = false)
    var periodStart: LocalDate = LocalDate.now()

    @Column(name = "period_end", nullable = false)
    var periodEnd: LocalDate = LocalDate.now()

    @Column(name = "system_amount", nullable = false, precision = 19, scale = 4)
    var systemAmount: BigDecimal = BigDecimal.ZERO

    @Column(name = "counterparty_amount", precision = 19, scale = 4)
    var counterpartyAmount: BigDecimal? = null

    @Column(name = "discrepancy_amount", nullable = false, precision = 19, scale = 4)
    var discrepancyAmount: BigDecimal = BigDecimal.ZERO

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: ReconciliationStatus = ReconciliationStatus.DRAFT

    @Column(name = "sent_at")
    var sentAt: LocalDateTime? = null

    @Column(name = "confirmed_at")
    var confirmedAt: LocalDateTime? = null

    @Column(name = "confirmed_by", length = 64)
    var confirmedBy: String? = null

    @Column(name = "remark")
    var remark: String? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "statement_id", nullable = false)
    var discrepancies: MutableList<ReconciliationDiscrepancy> = mutableListOf()
}
