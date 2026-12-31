package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 成本会计期间主表（严格顺序关账并冻结期末快照）。
 */
@Entity
@Table(
    name = "cost_accounting_period",
    uniqueConstraints = [UniqueConstraint(columnNames = ["period_key"])],
)
class CostAccountingPeriod : BaseEntity() {

    @Column(name = "period_key", nullable = false, length = 7)
    var periodKey: String = ""

    @Column(name = "period_start", nullable = false)
    var periodStart: LocalDate = LocalDate.now()

    @Column(name = "period_end", nullable = false)
    var periodEnd: LocalDate = LocalDate.now()

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    var status: AccountingPeriodStatus = AccountingPeriodStatus.OPEN

    @Column(name = "closed_by", length = 64)
    var closedBy: String? = null

    @Column(name = "closed_at")
    var closedAt: LocalDateTime? = null

    @Column(name = "snapshot_count", nullable = false)
    var snapshotCount: Int = 0

    @Column(name = "total_inventory_value_base", nullable = false, precision = 19, scale = 4)
    var totalInventoryValueBase: BigDecimal = BigDecimal.ZERO

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0
}
