package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CostVarianceType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal

/**
 * 成本差异台账：承载零库存、部分已售、防负触底、退货价差、追溯 COGS 调整与缺少成本依据。
 */
@Entity
@Table(
    name = "cost_variance_entry",
    uniqueConstraints = [UniqueConstraint(columnNames = ["variance_code"])],
)
class CostVarianceEntry : BaseEntity() {

    @Column(name = "variance_code", nullable = false, length = 64)
    var varianceCode: String = ""

    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "period_key", nullable = false, length = 7)
    var periodKey: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "variance_type", nullable = false, length = 32)
    var varianceType: CostVarianceType = CostVarianceType.MISSING_COST_BASIS

    @Column(name = "amount_base", nullable = false, precision = 19, scale = 4)
    var amountBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "source_doc_type", nullable = false, length = 32)
    var sourceDocType: String = ""

    @Column(name = "source_doc_code", nullable = false, length = 128)
    var sourceDocCode: String = ""

    @Column(name = "ledger_id")
    var ledgerId: Long? = null

    @Column(name = "adjustment_code", length = 64)
    var adjustmentCode: String? = null

    @Column(name = "remark", length = 500)
    var remark: String? = null
}
