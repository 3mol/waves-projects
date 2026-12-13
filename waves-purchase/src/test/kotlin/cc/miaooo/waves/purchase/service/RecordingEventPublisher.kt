package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher

/**
 * 记录型事件发布器（手写 fake）：沿用并发单测的做法——Kotlin 非空参数下 Mockito 的 any() 匹配器易踩 NPE，
 * 且成本/结算事件需要逐字段精确断言载荷，直接收集事件对象最直观。
 */
class RecordingEventPublisher(
    override val isTransactional: Boolean = false,
) : EventPublisher {

    val events = mutableListOf<DomainEvent<*, *>>()

    override fun publish(event: DomainEvent<*, *>) {
        events += event
    }

    inline fun <reified T : DomainEvent<*, *>> ofType(): List<T> = events.filterIsInstance<T>()
}
