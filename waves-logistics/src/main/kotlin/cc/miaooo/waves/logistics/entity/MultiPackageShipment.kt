package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.ShipmentStatus
import java.math.BigDecimal
import java.time.LocalDateTime

class MultiPackageShipment : BaseEntity() {
    var shipmentCode: String = ""
    var channelCode: String = ""
    var trackingNo: String = ""
    var destinationWarehouseCode: String = ""
    var destinationCountry: String = ""
    var destinationZone: String = ""
    var weight: BigDecimal? = null
    var freight: BigDecimal? = null
    var logisticsAttributes: MutableList<String> = mutableListOf()
    var status: ShipmentStatus = ShipmentStatus.CREATED
    var boxes: MutableList<MultiPackageShipmentBox> = mutableListOf()
    var dispatchedAt: LocalDateTime? = null
    var completedAt: LocalDateTime? = null
}

class MultiPackageShipmentBox(
    var id: Long = 0,
    var boxCode: String = "",
    var transferOrderCode: String = "",
    var status: BoxStatus = BoxStatus.CREATED,
    var items: MutableList<MultiPackageShipmentBoxItem> = mutableListOf(),
    var dispatchedAt: LocalDateTime? = null,
    var deliveredAt: LocalDateTime? = null
)

class MultiPackageShipmentBoxItem(
    var id: Long = 0,
    var skuCode: String = "",
    var quantity: Int = 0
)
