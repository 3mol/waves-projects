package cc.miaooo.waves.logistics.client.dto

import cc.miaooo.waves.common.dto.SkuQty
import java.math.BigDecimal

data class CreateMultiPackageShipmentRequest(
    val shipmentCode: String,
    val boxes: List<MultiPackageShipmentBoxDto>,
    val destinationWarehouseCode: String,
    val channelCode: String,
    val destinationCountry: String,
    val destinationZone: String,
    val weight: BigDecimal? = null,
    val logisticsAttributes: List<String> = emptyList(),
)

data class MultiPackageShipmentBoxDto(
    val boxCode: String,
    val transferOrderCode: String,
    val items: List<SkuQty>,
)

data class MultiPackageShipmentClientResponse(
    val shipmentCode: String,
    val trackingNo: String,
)
