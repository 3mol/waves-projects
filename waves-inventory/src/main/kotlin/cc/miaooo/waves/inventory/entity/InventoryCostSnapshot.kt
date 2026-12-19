package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Read Side：当前实时存货成本快照（按 warehouseCode + skuCode 唯一）。
 */
@Entity
@Table(
    name = "inventory_cost_snapshot",
    uniqueConstraints = [UniqueConstraint(columnNames = ["warehouse_code", "sku_code"])],
)
class InventoryCostSnapshot : BaseEntity() {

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

    @Column(name = "snapshot_version", nullable = false)
    var snapshotVersion: Long = 0

    @Column(name = "projection_epoch", nullable = false)
    var projectionEpoch: Long = 1

    @Column(name = "last_cost_change_at")
    var lastCostChangeAt: LocalDateTime? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0
}
