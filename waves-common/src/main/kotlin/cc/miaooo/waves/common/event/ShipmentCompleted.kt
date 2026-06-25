package cc.miaooo.waves.common.event

class ShipmentCompleted(
    override val aggregateId: String,
    override val payload: ShipmentCompletedPayload,
) : DomainEvent<String, ShipmentCompletedPayload>()
