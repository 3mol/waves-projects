package cc.miaooo.waves.inventory.client.dto

data class WarehouseClientResponse(
    val id: Long? = null,
    val code: String = "",
    val name: String = "",
    val type: String = "",
    val status: Int = 1
)

data class InventoryClientResponse(
    val id: Long? = null,
    val warehouseCode: String = "",
    val skuCode: String = "",
    val availableQty: Int = 0,
    val lockedQty: Int = 0,
    val inTransitQty: Int = 0,
    val unavailableQty: Int = 0,
    val totalQty: Int = 0
)

data class CreateInboundOrderRequest(
    val inboundOrderCode: String,
    val warehouseCode: String,
    val sourceType: String,
    val sourceCode: String,
    val items: List<InboundOrderItemDto>
)

data class InboundOrderItemDto(
    val skuCode: String,
    val quantity: Int
)

data class InboundOrderClientResponse(
    val id: Long? = null,
    val inboundOrderCode: String = "",
    val warehouseCode: String = "",
    val sourceType: String = "",
    val sourceCode: String = "",
    val status: String = "",
    val items: List<InboundOrderItemDto> = emptyList()
)

data class CreateOutboundOrderRequest(
    val outboundOrderCode: String,
    val warehouseCode: String,
    val sourceType: String,
    val sourceCode: String,
    val items: List<OutboundOrderItemDto>
)

data class OutboundOrderItemDto(
    val skuCode: String,
    val quantity: Int
)

data class OutboundOrderClientResponse(
    val id: Long? = null,
    val outboundOrderCode: String = "",
    val warehouseCode: String = "",
    val sourceType: String = "",
    val sourceCode: String = "",
    val status: String = "",
    val items: List<OutboundOrderItemDto> = emptyList()
)
