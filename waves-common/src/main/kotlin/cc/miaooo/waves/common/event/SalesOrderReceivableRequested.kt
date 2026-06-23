package cc.miaooo.waves.common.event

class SalesOrderReceivableRequested(
    override val aggregateId: String,
    override val payload: SettlementItemPayload,
) : DomainEvent<String, SettlementItemPayload>()
