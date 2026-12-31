package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version

@Entity
@Table(
    name = "inventory",
    uniqueConstraints = [UniqueConstraint(columnNames = ["warehouse_code", "sku_code"])],
)
class Inventory : BaseEntity() {

    @Column(name = "warehouse_code", nullable = false)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = ""

    @Column(name = "available_qty", nullable = false)
    var availableQty: Int = 0

    @Column(name = "locked_qty", nullable = false)
    var lockedQty: Int = 0

    @Column(name = "in_transit_qty", nullable = false)
    var inTransitQty: Int = 0

    @Column(name = "unavailable_qty", nullable = false)
    var unavailableQty: Int = 0

    @Version
    @Column(name = "version")
    var version: Long? = null
}
