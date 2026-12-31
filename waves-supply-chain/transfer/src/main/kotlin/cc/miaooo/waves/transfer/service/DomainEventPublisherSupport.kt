package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.entity.AggregateRoot
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * 应用层事件发布模板（docs/transfer-ddd/transfer-domain-design.md §4.1）：
 * - 当 [EventPublisher.isTransactional] 为 true（如 DB 模式下的 Transactional Outbox）时，
 *   在当前业务事务内同步落库且不吞异常，保证业务状态与发件箱严格同提交/同回滚；
 * - 否则（直发 Kafka / 测试桩）沿用事务提交后发布与异常兜底。
 */
@Component
object DomainEventPublisherSupport {

    private val log = LoggerFactory.getLogger(DomainEventPublisherSupport::class.java)

    fun publishDomainEvents(root: AggregateRoot, publisher: EventPublisher) {
        if (publisher.isTransactional) {
            root.pullDomainEvents().forEach { event: DomainEvent<*, *> ->
                publisher.publish(event)
            }
            return
        }
        val publish = {
            root.pullDomainEvents().forEach { event: DomainEvent<*, *> ->
                runCatching { publisher.publish(event) }
                    .onFailure { log.error("事件发布失败 aggregate=${event.aggregateId}", it) }
            }
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() = publish()
                }
            )
        } else {
            publish()
        }
    }
}
