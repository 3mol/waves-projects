package cc.miaooo.waves.common.event

/** 履约下发仓库事件：调拨单聚合消费触发 enterWarehouseProcessing（主文档 §5.1） */
class TransferFulfillmentDispatched(
    override val aggregateId: String,
    override val payload: TransferFulfillmentDispatchedPayload,
) : DomainEvent<String, TransferFulfillmentDispatchedPayload>()

data class TransferFulfillmentDispatchedPayload(
    val fulfillmentCode: String,
    val operatorId: String = "system",
    val operatorName: String = "系统",
)
