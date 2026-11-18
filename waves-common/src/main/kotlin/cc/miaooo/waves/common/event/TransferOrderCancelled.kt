package cc.miaooo.waves.common.event

/** 调拨单取消事件：履约聚合消费触发 evaluateCancellation（主文档 §5.1） */
class TransferOrderCancelled(
    override val aggregateId: String,
    override val payload: TransferOrderCancelledPayload,
) : DomainEvent<String, TransferOrderCancelledPayload>()

data class TransferOrderCancelledPayload(
    val transferOrderCode: String,
    val fulfillmentCode: String? = null,
    val reason: String? = null,
    val operatorId: String = "system",
    val operatorName: String = "系统",
)
