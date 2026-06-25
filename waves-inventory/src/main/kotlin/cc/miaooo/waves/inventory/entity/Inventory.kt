package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity

class Inventory : BaseEntity() {

    var warehouseCode: String = ""

    var skuCode: String = ""

    var availableQty: Int = 0

    var lockedQty: Int = 0

    var inTransitQty: Int = 0

    var unavailableQty: Int = 0
}
