package cc.miaooo.waves.common.event

/** 调拨计划取消事件：当前无清理型订阅方，为通知/统计预留（主文档 §5.1） */
class TransferPlanCancelled(
    override val aggregateId: String,
    override val payload: TransferPlanCancelledPayload,
) : DomainEvent<String, TransferPlanCancelledPayload>()

data class TransferPlanCancelledPayload(
    val transferPlanCode: String,
    val operatorId: String = "system",
    val operatorName: String = "系统",
)
