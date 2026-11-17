package cc.miaooo.waves.common.event

/** 履约单创建事件：调拨单聚合消费触发 joinFulfillment（主文档 §5.1） */
class TransferFulfillmentCreated(
    override val aggregateId: String,
    override val payload: TransferFulfillmentCreatedPayload,
) : DomainEvent<String, TransferFulfillmentCreatedPayload>()

data class TransferFulfillmentCreatedPayload(
    val fulfillmentCode: String,
    val memberOrderCodes: List<String>,
    val toWarehouseCode: String,
    val operatorId: String = "system",
    val operatorName: String = "系统",
)
