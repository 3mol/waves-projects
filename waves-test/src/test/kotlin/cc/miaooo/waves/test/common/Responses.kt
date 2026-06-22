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

data class SalesOrderResponse(
    val id: Long? = null,
    val salesOrderCode: String = "",
    val platformOrderNo: String = "",
    val salesPlatform: String = "",
    val status: String = "",
    val totalAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val items: List<SalesOrderItemResponse> = emptyList()
)

data class SalesOrderItemResponse(
    val skuCode: String = "",
    val goodsId: Long? = null,
    val quantity: Int = 0,
    val unitPrice: java.math.BigDecimal = java.math.BigDecimal.ZERO
)

data class FulfillmentOrderResponse(
    val id: Long? = null,
    val fulfillmentOrderCode: String = "",
    val salesOrderCode: String = "",
    val warehouseCode: String = "",
    val outboundOrderCode: String? = null,
    val status: String = "",
    val items: List<FulfillmentItemResponse> = emptyList(),
    val packages: List<PackageResponse> = emptyList()
)

data class FulfillmentItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0
)

data class PackageResponse(
    val id: Long? = null,
    val packageCode: String = "",
    val fulfillmentOrderCode: String = "",
    val weight: java.math.BigDecimal? = null,
    val shipmentCode: String? = null,
    val status: String = "",
    val items: List<PackageItemResponse> = emptyList()
)

data class PackageItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0
)

data class LogisticsChannelResponse(
    val id: Long? = null,
    val code: String = "",
    val name: String = "",
    val carrier: String = "",
    val type: String = "",
    val supportedLogisticsAttributes: List<String> = emptyList(),
    val enabled: Boolean = true
)

data class FreightTemplateResponse(
    val id: Long? = null,
    val code: String = "",
    val channelCode: String = "",
    val destinationZone: String = "",
    val firstWeight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val firstWeightPrice: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val additionalWeight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val additionalWeightPrice: java.math.BigDecimal = java.math.BigDecimal.ZERO
)

data class ShipmentResponse(
    val id: Long? = null,
    val shipmentCode: String = "",
    val packageCode: String = "",
    val channelCode: String = "",
    val trackingNo: String = "",
    val status: String = "",
    val freight: java.math.BigDecimal? = null,
    val destinationCountry: String = "",
    val destinationZone: String = "",
    val weight: java.math.BigDecimal? = null,
    val logisticsAttributes: List<String> = emptyList(),
    val events: List<ShipmentEventResponse> = emptyList()
)

data class ShipmentEventResponse(
    val id: Long = 0,
    val shipmentCode: String = "",
    val eventTime: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    val location: String = "",
    val description: String = "",
    val statusCode: String? = null
)

data class FreightResponse(
    val channelCode: String = "",
    val destinationZone: String = "",
    val weight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val freight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val templateCode: String = ""
)
