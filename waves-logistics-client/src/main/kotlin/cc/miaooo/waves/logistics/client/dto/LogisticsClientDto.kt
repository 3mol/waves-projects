package cc.miaooo.waves.logistics.client.dto

import java.math.BigDecimal

data class CreateShipmentRequest(
    val shipmentCode: String,
    val packageCode: String,
    val channelCode: String,
    val destinationCountry: String,
    val destinationZone: String,
    val logisticsAttributes: List<String> = emptyList(),
    val weight: BigDecimal? = null
)

data class ShipmentClientResponse(
    val id: Long? = null,
    val shipmentCode: String = "",
    val packageCode: String = "",
    val channelCode: String = "",
    val trackingNo: String = "",
    val status: String = "",
    val freight: BigDecimal? = null
)

