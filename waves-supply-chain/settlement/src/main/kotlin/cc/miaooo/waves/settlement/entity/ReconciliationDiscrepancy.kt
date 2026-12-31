package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.DiscrepancyResolution
import cc.miaooo.waves.common.enum.DiscrepancyType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 对账差异明细表。
 */
@Entity
@Table(
    name = "reconciliation_discrepancy",
    uniqueConstraints = [UniqueConstraint(columnNames = ["discrepancy_code"])],
)
class ReconciliationDiscrepancy : BaseEntity() {

    @Column(name = "discrepancy_code", nullable = false, length = 64)
    var discrepancyCode: String = ""

    @Column(name = "source_code", length = 64)
    var sourceCode: String? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "discrepancy_type", nullable = false, length = 32)
    var discrepancyType: DiscrepancyType = DiscrepancyType.PRICE_DIFF

    @Column(name = "system_amount", nullable = false, precision = 19, scale = 4)
    var systemAmount: BigDecimal = BigDecimal.ZERO

    @Column(name = "counterparty_amount", nullable = false, precision = 19, scale = 4)
    var counterpartyAmount: BigDecimal = BigDecimal.ZERO

    @Column(name = "diff_amount", nullable = false, precision = 19, scale = 4)
    var diffAmount: BigDecimal = BigDecimal.ZERO

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution", length = 32)
    var resolution: DiscrepancyResolution? = null

    @Column(name = "resolution_note", length = 500)
    var resolutionNote: String? = null

    @Column(name = "generated_item_code", length = 64)
    var generatedItemCode: String? = null

    @Column(name = "resolved_by", length = 64)
    var resolvedBy: String? = null

    @Column(name = "resolved_at")
    var resolvedAt: LocalDateTime? = null
}
