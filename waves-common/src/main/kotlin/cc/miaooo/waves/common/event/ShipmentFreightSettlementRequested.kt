package cc.miaooo.waves.common.event

class ShipmentFreightSettlementRequested(
    override val aggregateId: String,
    override val payload: SettlementItemPayload,
) : DomainEvent<String, SettlementItemPayload>()
