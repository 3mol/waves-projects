package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import java.math.BigDecimal

class PurchaseReturn : BaseEntity() {

    var returnCode: String = ""

    var supplierCode: String = ""

    var purchaseOrderCode: String? = null

    var status: PurchaseReturnStatus = PurchaseReturnStatus.DRAFT

    var items: MutableList<ReturnItem> = mutableListOf()
}

class ReturnItem {
    var skuCode: String = ""
    var quantity: Int = 0
    var unitPrice: BigDecimal = BigDecimal.ZERO

    constructor()

    constructor(skuCode: String, quantity: Int, unitPrice: BigDecimal) {
        this.skuCode = skuCode
        this.quantity = quantity
        this.unitPrice = unitPrice
    }
}
