package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType

class InboundOrder : BaseEntity() {

    var inboundOrderCode: String = ""

    var warehouseCode: String = ""

    var sourceType: InboundSourceType = InboundSourceType.MANUAL

    var sourceCode: String = ""

    var status: InboundOrderStatus = InboundOrderStatus.PROCESSING

    var items: MutableList<InboundOrderItem> = mutableListOf()
}

class InboundOrderItem {
    var skuCode: String = ""
    var quantity: Int = 0

    constructor()

    constructor(skuCode: String, quantity: Int) {
        this.skuCode = skuCode
        this.quantity = quantity
    }
}
