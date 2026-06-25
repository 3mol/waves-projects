package cc.miaooo.waves.common.event

data class TransferCompletedPayload(
    val transferOrderCode: String,
    val fromWarehouseCode: String,
    val toWarehouseCode: String,
    val items: List<TransferItemSnapshot>,
)
