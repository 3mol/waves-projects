package cc.miaooo.waves.common.event

class PurchaseReturnSettlementRequested(
    override val aggregateId: String,
    override val payload: SettlementItemPayload,
) : DomainEvent<String, SettlementItemPayload>()
