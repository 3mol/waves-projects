package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import org.slf4j.Logger

/**
 * 采购域结算 / 成本联动事件的统一发布约定：
 * - 事务型发布器（Transactional Outbox，db profile）：异常必须向上抛出，保证「业务状态与事件原子落库」；
 * - 直发 Kafka（in-memory profile）：沿用既有收退货结算事件的 fire-and-forget 约定——失败只告警，不阻断主流程。
 */
internal fun EventPublisher.publishOrWarn(event: DomainEvent<*, *>, logger: Logger) {
    if (isTransactional) {
        publish(event)
        return
    }
    try {
        publish(event)
    } catch (e: Exception) {
        logger.warn(
            "发布采购领域事件失败（不影响主流程）: topic={}, aggregateId={}, {}",
            event::class.simpleName, event.aggregateId, e.message,
        )
    }
}
