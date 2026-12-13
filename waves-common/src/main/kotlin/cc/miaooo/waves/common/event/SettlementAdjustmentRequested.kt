package cc.miaooo.waves.common.event

/**
 * 结算调账请求事件（`waves-purchase` 价差调账单 / 附加费用经 Outbox 发布，`waves-settlement` 消费）。
 * Topic = `SettlementAdjustmentRequested`，Key = `sourceCode`；
 * 消费方继续依赖 `(source_type, source_code)` 唯一约束保证重投幂等。
 */
class SettlementAdjustmentRequested(
    override val aggregateId: String,
    override val payload: SettlementItemPayload,
) : DomainEvent<String, SettlementItemPayload>()
