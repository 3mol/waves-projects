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
 * 事务提交后发布聚合收集的领域事件；无事务环境（in-memory profile）则立即发布。
 * 保证「事件不早于状态落库」（D2），消除事务回滚但事件已发出的幻影事件窗口。
 */
@Component
object DomainEventPublisherSupport {

    private val log = LoggerFactory.getLogger(DomainEventPublisherSupport::class.java)

    fun publishDomainEvents(root: AggregateRoot, publisher: EventPublisher) {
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
