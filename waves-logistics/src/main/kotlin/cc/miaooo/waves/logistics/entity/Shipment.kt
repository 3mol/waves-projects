package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ShipmentStatus
import java.math.BigDecimal
import java.time.LocalDateTime

class Shipment : BaseEntity() {
    var shipmentCode: String = ""
    var packageCode: String = ""
    var channelCode: String = ""
    var trackingNo: String = ""
    var status: ShipmentStatus = ShipmentStatus.CREATED
    var freight: BigDecimal? = null
    var destinationCountry: String = ""
    var destinationZone: String = ""
    var weight: BigDecimal? = null
    var logisticsAttributes: MutableList<String> = mutableListOf()
    var events: MutableList<ShipmentEvent> = mutableListOf()
}

class ShipmentEvent(
    var id: Long = 0,
    var shipmentCode: String = "",
    var eventTime: LocalDateTime = LocalDateTime.now(),
    var location: String = "",
    var description: String = "",
    var statusCode: String? = null
)
