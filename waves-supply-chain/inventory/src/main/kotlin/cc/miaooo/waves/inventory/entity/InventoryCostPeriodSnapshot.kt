package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal

/**
 * 会计期间期末冻结快照（月结关账基线 & CQRS 事件重放 Checkpoint）。
 */
@Entity
@Table(
    name = "inventory_cost_period_snapshot",
    uniqueConstraints = [UniqueConstraint(columnNames = ["period_key", "warehouse_code", "sku_code"])],
)
class InventoryCostPeriodSnapshot : BaseEntity() {

    @Column(name = "period_key", nullable = false, length = 7)
    var periodKey: String = ""

    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "on_hand_qty", nullable = false)
    var onHandQty: Int = 0

    @Column(name = "total_cost_base", nullable = false, precision = 19, scale = 4)
    var totalCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "moving_avg_unit_cost", nullable = false, precision = 19, scale = 6)
    var movingAvgUnitCost: BigDecimal = BigDecimal.ZERO

    @Column(name = "last_ledger_seq", nullable = false)
    var lastLedgerSeq: Long = 0

    @Column(name = "projection_epoch", nullable = false)
    var projectionEpoch: Long = 1
}
