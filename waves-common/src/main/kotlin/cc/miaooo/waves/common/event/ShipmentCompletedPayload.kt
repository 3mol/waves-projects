package cc.miaooo.waves.common.event

data class ShipmentCompletedPayload(
    val shipmentCode: String,
    val destinationWarehouseCode: String,
    val boxes: List<ShipmentBoxPayload>,
)

data class ShipmentBoxPayload(
    val boxCode: String,
    val transferOrderCode: String,
    val items: List<TransferItemSnapshot>,
)
