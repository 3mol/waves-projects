package cc.miaooo.waves.common.event

/** 调拨单确认事件：计划聚合消费触发 startPerforming（主文档 §5.1） */
class TransferOrderConfirmed(
    override val aggregateId: String,
    override val payload: TransferOrderConfirmedPayload,
) : DomainEvent<String, TransferOrderConfirmedPayload>()

data class TransferOrderConfirmedPayload(
    val transferOrderCode: String,
    val transferPlanCode: String,
    val toWarehouseCode: String,
    val operatorId: String = "system",
    val operatorName: String = "系统",
)
