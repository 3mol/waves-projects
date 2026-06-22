package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import java.math.BigDecimal

class PurchaseOrder : BaseEntity() {

    var purchaseOrderCode: String = ""

    var supplierCode: String = ""

    var status: PurchaseOrderStatus = PurchaseOrderStatus.DRAFT

    var totalAmount: BigDecimal = BigDecimal.ZERO

    var items: MutableList<PurchaseOrderItem> = mutableListOf()
}

class PurchaseOrderItem {
    var skuCode: String = ""
    var quantity: Int = 0
    var unitPrice: BigDecimal = BigDecimal.ZERO
    var receivedQuantity: Int = 0

    constructor()

    constructor(skuCode: String, quantity: Int, unitPrice: BigDecimal) {
        this.skuCode = skuCode
        this.quantity = quantity
        this.unitPrice = unitPrice
    }
}
