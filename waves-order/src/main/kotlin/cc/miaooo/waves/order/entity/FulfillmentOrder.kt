package cc.miaooo.waves.order.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.FulfillmentStatus

class FulfillmentOrder : BaseEntity() {

    var fulfillmentOrderCode: String = ""

    var salesOrderCode: String = ""

    var warehouseCode: String = ""

    var outboundOrderCode: String? = null

    var status: FulfillmentStatus = FulfillmentStatus.PENDING

    var items: MutableList<FulfillmentItem> = mutableListOf()

    var packages: MutableList<Package> = mutableListOf()
}

class FulfillmentItem(
    var skuCode: String = "",
    var quantity: Int = 0
)
