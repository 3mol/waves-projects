package cc.miaooo.waves.test.common

/** Local response DTOs. Only fields the tests actually assert on. */

data class InventoryResponse(
    val id: Long? = null,
    val warehouseCode: String = "",
    val skuCode: String = "",
    val availableQty: Int = 0,
    val lockedQty: Int = 0,
    val unavailableQty: Int = 0
)

data class InventoryTransactionResponse(
    val id: Long? = null,
    val warehouseCode: String = "",
    val skuCode: String = "",
    val txType: String = "",
    val qtyType: String = "",
    val quantity: Int = 0,
    val balanceBefore: Int = 0,
    val balanceAfter: Int = 0,
    val referenceCode: String = "",
    val referenceType: String = ""
)

data class OutboundOrderResponse(
    val id: Long? = null,
    val outboundOrderCode: String = "",
    val status: String = "",
    val sourceType: String = ""
)

data class InboundOrderResponse(
    val id: Long? = null,
    val inboundOrderCode: String = "",
    val status: String = ""
)

data class PurchaseOrderResponse(
    val id: Long? = null,
    val purchaseOrderCode: String = "",
    val supplierCode: String = "",
    val status: String = "",
    val items: List<PurchaseOrderItemResponse> = emptyList()
)

data class PurchaseOrderItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0,
    val receivedQuantity: Int = 0
)

data class ReceiveOrderResponse(
    val id: Long? = null,
    val receiveOrderCode: String = "",
    val status: String = ""
)
