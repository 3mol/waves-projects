package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal

/**
 * 红冲 / 蓝减 / 蓝补 / 人工重估指令主表。
 */
@Entity
@Table(
    name = "inventory_cost_adjustment",
    uniqueConstraints = [UniqueConstraint(columnNames = ["adjustment_code"])],
)
class InventoryCostAdjustment : BaseEntity() {

    @Column(name = "adjustment_code", nullable = false, length = 64)
    var adjustmentCode: String = ""

    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_type", nullable = false, length = 32)
    var adjustmentType: CostAdjustmentType = CostAdjustmentType.BLUE_DEDUCTION

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_mode", nullable = false, length = 32)
    var adjustmentMode: CostAdjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT

    @Enumerated(EnumType.STRING)
    @Column(name = "allocation_strategy", length = 32)
    var allocationStrategy: CostSnapshotAllocationStrategy? = null

    @Column(name = "source_doc_type", nullable = false, length = 32)
    var sourceDocType: String = ""

    @Column(name = "source_doc_code", nullable = false, length = 128)
    var sourceDocCode: String = ""

    @Column(name = "target_ledger_id")
    var targetLedgerId: Long? = null

    @Column(name = "batch_adjust_code", length = 64)
    var batchAdjustCode: String? = null

    @Column(name = "original_batch_qty")
    var originalBatchQty: Int? = null

    @Column(name = "delta_qty", nullable = false)
    var deltaQty: Int = 0

    @Column(name = "delta_cost_base", nullable = false, precision = 19, scale = 4)
    var deltaCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "absorbed_cost_base", nullable = false, precision = 19, scale = 4)
    var absorbedCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "variance_cost_base", nullable = false, precision = 19, scale = 4)
    var varianceCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "period_key", nullable = false, length = 7)
    var periodKey: String = ""

    @Column(name = "reason_code", nullable = false, length = 64)
    var reasonCode: String = ""

    @Column(name = "reason_detail", nullable = false, length = 500)
    var reasonDetail: String = ""

    @Column(name = "operator_id", nullable = false, length = 64)
    var operatorId: String = "SYSTEM"

    @Column(name = "audit_code", nullable = false, length = 64)
    var auditCode: String = ""
}
