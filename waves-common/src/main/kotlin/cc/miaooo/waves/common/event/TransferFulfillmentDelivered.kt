package cc.miaooo.waves.common.event

/** 履约签收事件（ShipmentCompleted 消费链发布）：调拨单聚合消费触发 applyDelivered（主文档 §5.1） */
class TransferFulfillmentDelivered(
    override val aggregateId: String,
    override val payload: TransferFulfillmentDeliveredPayload,
) : DomainEvent<String, TransferFulfillmentDeliveredPayload>()

data class TransferFulfillmentDeliveredPayload(
    val fulfillmentCode: String,
    val shipmentCode: String,
    val orders: List<TransferFulfillmentOrderSnapshot>,
)
