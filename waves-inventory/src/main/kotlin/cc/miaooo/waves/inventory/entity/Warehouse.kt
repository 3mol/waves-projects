package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.WarehouseType

class Warehouse : BaseEntity() {

    var code: String = ""

    var name: String = ""

    var address: String = ""

    var type: WarehouseType = WarehouseType.SELF_OWNED

    var status: Int = 1
}
