package cc.miaooo.waves.common.event

/** 履约交运事件：调拨单聚合消费触发 applyDispatched（主文档 §5.1） */
class TransferFulfillmentTransported(
    override val aggregateId: String,
    override val payload: TransferFulfillmentTransportedPayload,
) : DomainEvent<String, TransferFulfillmentTransportedPayload>()

data class TransferFulfillmentTransportedPayload(
    val fulfillmentCode: String,
    val shipmentCode: String,
    val orders: List<TransferFulfillmentOrderSnapshot>,
)

/** 单据级分配结果快照（交运/签收事件共用；items = AllocationLine 行） */
data class TransferFulfillmentOrderSnapshot(
    val transferOrderCode: String,
    val items: List<TransferItemSnapshot>,
    val allDispatched: Boolean = false,
    val allDelivered: Boolean = false,
)
