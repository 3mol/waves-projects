package cc.miaooo.waves.common.event

/** 履约单取消事件：调拨单聚合消费触发 leaveFulfillment（主文档 §5.1） */
class TransferFulfillmentCancelled(
    override val aggregateId: String,
    override val payload: TransferFulfillmentCancelledPayload,
) : DomainEvent<String, TransferFulfillmentCancelledPayload>()

enum class TransferFulfillmentCancelCause {
    /** 成员调拨单全部取消导致的级联取消 */
    MEMBER_CANCELLED,

    /** 人工取消 */
    MANUAL,
}

data class TransferFulfillmentCancelledPayload(
    val fulfillmentCode: String,
    val cause: TransferFulfillmentCancelCause,
    val operatorId: String = "system",
    val operatorName: String = "系统",
)
