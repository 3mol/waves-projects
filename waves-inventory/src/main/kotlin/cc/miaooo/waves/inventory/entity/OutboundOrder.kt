package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.OutboundSourceType

class OutboundOrder : BaseEntity() {

    var outboundOrderCode: String = ""

    var warehouseCode: String = ""

    var sourceType: OutboundSourceType = OutboundSourceType.MANUAL

    var sourceCode: String = ""

    var status: OutboundOrderStatus = OutboundOrderStatus.PROCESSING

    var items: MutableList<OutboundOrderItem> = mutableListOf()
}

class OutboundOrderItem {
    var skuCode: String = ""
    var quantity: Int = 0
    var confirmedQuantity: Int = 0

    constructor()

    constructor(skuCode: String, quantity: Int) {
        this.skuCode = skuCode
        this.quantity = quantity
    }
}
