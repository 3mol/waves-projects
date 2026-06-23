package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.entity.BaseEntity
import java.time.LocalDateTime
import java.util.UUID

/**
 * 所有领域事件的统一基类。
 * - eventId: 事件唯一标识，构造时自动生成 UUID。
 * - occurredAt: 事件发生时间，构造时取当前时间。
 * - aggregateId: 聚合根标识，子类提供。
 * - payload: 事件业务负载，子类提供。
 *
 * 注：继承自 BaseEntity 的 id/createdAt/updatedAt 仅为兼容项目既有基类，
 * 事件场景下消费方应只读 eventId 与 occurredAt。
 */
abstract class DomainEvent<A, P> : BaseEntity() {
    val eventId: String = UUID.randomUUID().toString()
    val occurredAt: LocalDateTime = LocalDateTime.now()
    abstract val aggregateId: A
    abstract val payload: P
}
