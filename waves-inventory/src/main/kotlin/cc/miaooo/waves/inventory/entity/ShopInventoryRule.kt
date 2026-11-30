package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SellableStockSource
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal

@Entity
@Table(
    name = "shop_inventory_rule",
    uniqueConstraints = [UniqueConstraint(name = "uk_shop_inventory_rule_shop_code", columnNames = ["shop_code"])],
)
class ShopInventoryRule : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "logical_stock_mode", nullable = false, length = 32)
    var logicalStockMode: LogicalStockMode = LogicalStockMode.DISABLED

    @Column(name = "share_ratio", nullable = false, precision = 5, scale = 4)
    var shareRatio: BigDecimal = BigDecimal.ZERO

    @Enumerated(EnumType.STRING)
    @Column(name = "sellable_source", nullable = false, length = 32)
    var sellableSource: SellableStockSource = SellableStockSource.CENTRAL

    @Column(name = "warehouse_regions", nullable = false, columnDefinition = "TEXT")
    var warehouseRegionsJson: String = "[]"

    @Column(name = "warehouse_codes", nullable = false, columnDefinition = "TEXT")
    var warehouseCodesJson: String = "[]"

    @Column(name = "safety_stock", nullable = false)
    var safetyStock: Int = 0

    @Column(name = "report_enabled", nullable = false)
    var reportEnabled: Boolean = false

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
