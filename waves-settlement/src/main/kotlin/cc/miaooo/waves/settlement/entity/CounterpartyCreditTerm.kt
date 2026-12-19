package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.CreditTermType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal

/**
 * 往来方账期配置表。
 */
@Entity
@Table(
    name = "counterparty_credit_term",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["term_code"]),
        UniqueConstraint(columnNames = ["counterparty_type", "counterparty_code"]),
    ],
)
class CounterpartyCreditTerm : BaseEntity() {

    @Column(name = "term_code", nullable = false, length = 64)
    var termCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "counterparty_type", nullable = false, length = 32)
    var counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER

    @Column(name = "counterparty_code", nullable = false, length = 64)
    var counterpartyCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "term_type", nullable = false, length = 32)
    var termType: CreditTermType = CreditTermType.NET_DAYS

    @Column(name = "net_days", nullable = false)
    var netDays: Int = 0

    @Column(name = "cutoff_day")
    var cutoffDay: Int? = null

    @Column(name = "payment_day")
    var paymentDay: Int? = null

    @Column(name = "default_currency", nullable = false, length = 16)
    var defaultCurrency: String = "CNY"

    @Column(name = "credit_limit_base", precision = 19, scale = 4)
    var creditLimitBase: BigDecimal? = null

    @Column(name = "status", nullable = false)
    var status: Int = 1

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0
}
