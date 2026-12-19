package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Read Side：多 Epoch / 多版本价格快照时间线（绝不覆写旧行）。
 */
@Entity
@Table(
    name = "inventory_cost_price_snapshot",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["warehouse_code", "sku_code", "projection_epoch", "snapshot_version"]),
    ],
)
class InventoryCostPriceSnapshot : BaseEntity() {

    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "projection_epoch", nullable = false)
    var projectionEpoch: Long = 1

    @Column(name = "snapshot_version", nullable = false)
    var snapshotVersion: Long = 0

    @Column(name = "ledger_seq", nullable = false)
    var ledgerSeq: Long = 0

    @Column(name = "ledger_id", nullable = false)
    var ledgerId: Long = 0

    @Column(name = "effective_at", nullable = false)
    var effectiveAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "change_type", nullable = false, length = 32)
    var changeType: String = ""

    @Column(name = "qty_before", nullable = false)
    var qtyBefore: Int = 0

    @Column(name = "qty_after", nullable = false)
    var qtyAfter: Int = 0

    @Column(name = "total_cost_before", nullable = false, precision = 19, scale = 4)
    var totalCostBefore: BigDecimal = BigDecimal.ZERO

    @Column(name = "total_cost_after", nullable = false, precision = 19, scale = 4)
    var totalCostAfter: BigDecimal = BigDecimal.ZERO

    @Column(name = "unit_cost_before", nullable = false, precision = 19, scale = 6)
    var unitCostBefore: BigDecimal = BigDecimal.ZERO

    @Column(name = "unit_cost_after", nullable = false, precision = 19, scale = 6)
    var unitCostAfter: BigDecimal = BigDecimal.ZERO

    @Column(name = "is_active", nullable = false)
    var isActive: Boolean = true

    @Column(name = "superseded_by_epoch")
    var supersededByEpoch: Long? = null

    @Column(name = "adjustment_code", length = 64)
    var adjustmentCode: String? = null

    @Column(name = "audit_code", nullable = false, length = 64)
    var auditCode: String = ""
}
