package cc.miaooo.waves.common.event

class TransferCompleted(
    override val aggregateId: String,
    override val payload: TransferCompletedPayload,
) : DomainEvent<String, TransferCompletedPayload>()
