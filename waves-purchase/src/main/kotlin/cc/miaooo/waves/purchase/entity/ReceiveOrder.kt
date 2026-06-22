package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ReceiveOrderStatus

class ReceiveOrder : BaseEntity() {

    var receiveOrderCode: String = ""

    var supplierCode: String = ""

    var warehouseCode: String = ""

    var status: ReceiveOrderStatus = ReceiveOrderStatus.DRAFT

    var items: MutableList<ReceiveOrderItem> = mutableListOf()
}

class ReceiveOrderItem {
    var purchaseOrderCode: String = ""
    var skuCode: String = ""
    var quantity: Int = 0

    constructor()

    constructor(purchaseOrderCode: String, skuCode: String, quantity: Int) {
        this.purchaseOrderCode = purchaseOrderCode
        this.skuCode = skuCode
        this.quantity = quantity
    }
}
