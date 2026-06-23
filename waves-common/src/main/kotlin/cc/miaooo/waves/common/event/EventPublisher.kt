package cc.miaooo.waves.common.event

interface EventPublisher {
    fun publish(event: DomainEvent<*, *>)
}
