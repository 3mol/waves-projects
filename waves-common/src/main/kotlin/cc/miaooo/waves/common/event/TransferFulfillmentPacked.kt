package cc.miaooo.waves.common.event

/** 履约装箱完成事件：调拨单聚合消费触发 markPacked（主文档 §5.1） */
class TransferFulfillmentPacked(
    override val aggregateId: String,
    override val payload: TransferFulfillmentPackedPayload,
) : DomainEvent<String, TransferFulfillmentPackedPayload>()

data class TransferFulfillmentPackedPayload(
    val fulfillmentCode: String,
    val boxes: List<TransferFulfillmentBoxSnapshot>,
)

data class TransferFulfillmentBoxSnapshot(
    val boxCode: String,
    val transferOrderCode: String?,
    val items: List<TransferItemSnapshot>,
)
