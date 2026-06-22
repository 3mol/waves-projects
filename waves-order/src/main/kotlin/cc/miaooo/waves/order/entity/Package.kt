package cc.miaooo.waves.order.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PackageStatus
import java.math.BigDecimal

class Package : BaseEntity() {

    var packageCode: String = ""

    var fulfillmentOrderCode: String = ""

    var weight: BigDecimal? = null

    var shipmentCode: String? = null

    var status: PackageStatus = PackageStatus.CREATED

    var items: MutableList<PackageItem> = mutableListOf()
}

class PackageItem(
    var skuCode: String = "",
    var quantity: Int = 0
)
