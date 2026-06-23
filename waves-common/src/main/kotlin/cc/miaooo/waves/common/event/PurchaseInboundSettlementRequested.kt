package cc.miaooo.waves.common.event

class PurchaseInboundSettlementRequested(
    override val aggregateId: String,
    override val payload: SettlementItemPayload,
) : DomainEvent<String, SettlementItemPayload>()
