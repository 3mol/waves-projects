package cc.miaooo.waves.common.event

/** 履约单追加成员事件：调拨单聚合消费触发 joinFulfillment（主文档 §5.1） */
class TransferFulfillmentMemberAdded(
    override val aggregateId: String,
    override val payload: TransferFulfillmentMemberAddedPayload,
) : DomainEvent<String, TransferFulfillmentMemberAddedPayload>()

data class TransferFulfillmentMemberAddedPayload(
    val fulfillmentCode: String,
    val transferOrderCode: String,
    /** true = 成员并入已下发的履约，消费方需补 enterWarehouseProcessing */
    val warehouseProcessing: Boolean,
    val operatorId: String = "system",
    val operatorName: String = "系统",
)
