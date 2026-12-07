package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.LogicalStockMode
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

@Entity
@Table(
    name = "logical_inventory",
    uniqueConstraints = [UniqueConstraint(name = "uk_logical_inventory_shop_sku", columnNames = ["shop_code", "sku_code"])],
)
class LogicalInventory : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "scope_key", nullable = false, length = 255)
    var scopeKey: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "logical_mode", nullable = false, length = 32)
    var logicalMode: LogicalStockMode = LogicalStockMode.DISABLED

    @Column(name = "central_qty", nullable = false)
    var centralQty: Int = 0

    @Column(name = "allocated_qty", nullable = false)
    var allocatedQty: Int = 0

    @Column(name = "ratio_normalized", nullable = false)
    var ratioNormalized: Boolean = false

    @Column(name = "calc_version", nullable = false)
    var calcVersion: Long = 0L
}
