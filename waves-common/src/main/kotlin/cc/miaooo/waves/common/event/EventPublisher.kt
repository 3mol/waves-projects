package cc.miaooo.waves.common.event

interface EventPublisher {
    fun publish(event: DomainEvent<*, *>)

    /**
     * 指示发布器是否与当前业务数据库事务绑定（例如 Transactional Outbox）。
     * 为 true 时业务服务应在事务内同步调用 [publish] 且不吞异常，保证业务状态与事件原子落库；
     * 为 false 时（直发 Kafka）可沿用 afterCommit 延迟发布与异常兜底。
     */
    val isTransactional: Boolean
        get() = false
}
