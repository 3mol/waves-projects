package cc.miaooo.waves.logging.kafka

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import cc.miaooo.waves.logging.support.TopicExclusionMatcher
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.core.Ordered
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory
import org.springframework.kafka.config.ContainerCustomizer
import org.springframework.kafka.listener.AbstractMessageListenerContainer
import org.springframework.kafka.listener.BatchInterceptor
import org.springframework.kafka.listener.CompositeBatchInterceptor
import org.springframework.kafka.listener.CompositeRecordInterceptor
import org.springframework.kafka.listener.RecordInterceptor
import org.springframework.util.ReflectionUtils
import java.time.Clock
import java.util.Collections
import java.util.IdentityHashMap

/**
 * 自动为所有 [AbstractKafkaListenerContainerFactory] 挂载容器定制器，
 * 在保持既有 `ContainerCustomizer`、`RecordInterceptor`、`BatchInterceptor` 行为不变的前提下，
 * 组合接入目标 Listener 类粒度的入口日志拦截器。
 *
 * 构造期仅保存 [ObjectProvider]，将配置属性与 [ObjectMapper] 解析延迟到容器初始化阶段，
 * 避免 [BeanPostProcessor] 过早实例化容器中的业务 Bean。
 */
class KafkaListenerLoggingContainerFactoryPostProcessor(
    private val propertiesProvider: ObjectProvider<WavesLoggingProperties>,
    private val objectMapperProvider: ObjectProvider<ObjectMapper>,
    private val clockProvider: ObjectProvider<Clock>,
) : BeanPostProcessor, Ordered {

    private val customizedContainers = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())

    override fun getOrder(): Int = Ordered.LOWEST_PRECEDENCE

    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
        if (bean is AbstractKafkaListenerContainerFactory<*, *, *>) {
            wrapContainerCustomizer(bean)
        }
        return bean
    }

    @Suppress("UNCHECKED_CAST")
    private fun wrapContainerCustomizer(factory: AbstractKafkaListenerContainerFactory<*, *, *>) {
        val existing = KafkaListenerTargetResolver.readField(
            AbstractKafkaListenerContainerFactory::class.java,
            factory,
            "containerCustomizer",
        ) as? ContainerCustomizer<Any, Any, AbstractMessageListenerContainer<Any, Any>>

        if (existing is LoggingContainerCustomizer) {
            return
        }

        val wrapper = LoggingContainerCustomizer(existing)
        val typedFactory = factory as AbstractKafkaListenerContainerFactory<AbstractMessageListenerContainer<Any, Any>, Any, Any>
        typedFactory.setContainerCustomizer(wrapper)
    }

    internal fun customizeContainer(container: AbstractMessageListenerContainer<*, *>) {
        synchronized(customizedContainers) {
            if (!customizedContainers.add(container)) {
                return
            }
        }

        val properties = propertiesProvider.ifAvailable ?: return
        if (!properties.enabled || !properties.kafka.enabled) {
            return
        }

        val target = KafkaListenerTargetResolver.resolve(container) ?: return
        val objectMapper = objectMapperProvider.getIfAvailable { LogPayloadFormatter.fallbackObjectMapper() }
        val clock = clockProvider.getIfAvailable { Clock.systemDefaultZone() }
        val formatter = LogPayloadFormatter(objectMapper, properties)
        val topicMatcher = TopicExclusionMatcher(properties.kafka.excludeTopics)
        val groupId = container.containerProperties.groupId

        if (KafkaListenerTargetResolver.isBatchListener(container)) {
            attachBatchInterceptor(container, target, groupId, properties, topicMatcher, formatter, clock)
        } else {
            attachRecordInterceptor(container, target, groupId, properties, topicMatcher, formatter, clock)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun attachRecordInterceptor(
        container: AbstractMessageListenerContainer<*, *>,
        target: KafkaListenerTarget,
        groupId: String?,
        properties: WavesLoggingProperties,
        topicMatcher: TopicExclusionMatcher,
        formatter: LogPayloadFormatter,
        clock: Clock,
    ) {
        val existing = KafkaListenerTargetResolver.readField(
            AbstractMessageListenerContainer::class.java,
            container,
            "recordInterceptor",
        ) as? RecordInterceptor<Any, Any>

        if (containsLoggingRecordInterceptor(existing)) {
            return
        }

        val loggingInterceptor = KafkaListenerLoggingRecordInterceptor(
            target = target,
            containerGroupId = groupId,
            properties = properties,
            topicMatcher = topicMatcher,
            formatter = formatter,
            clock = clock,
        )

        val typedContainer = container as AbstractMessageListenerContainer<Any, Any>
        val finalInterceptor: RecordInterceptor<Any, Any> = if (existing != null) {
            CompositeRecordInterceptor(loggingInterceptor, existing)
        } else {
            loggingInterceptor
        }
        typedContainer.setRecordInterceptor(finalInterceptor)
    }

    @Suppress("UNCHECKED_CAST")
    private fun attachBatchInterceptor(
        container: AbstractMessageListenerContainer<*, *>,
        target: KafkaListenerTarget,
        groupId: String?,
        properties: WavesLoggingProperties,
        topicMatcher: TopicExclusionMatcher,
        formatter: LogPayloadFormatter,
        clock: Clock,
    ) {
        val existing = KafkaListenerTargetResolver.readField(
            AbstractMessageListenerContainer::class.java,
            container,
            "batchInterceptor",
        ) as? BatchInterceptor<Any, Any>

        if (containsLoggingBatchInterceptor(existing)) {
            return
        }

        val loggingInterceptor = KafkaListenerLoggingBatchInterceptor(
            target = target,
            containerGroupId = groupId,
            properties = properties,
            topicMatcher = topicMatcher,
            formatter = formatter,
            clock = clock,
        )

        val typedContainer = container as AbstractMessageListenerContainer<Any, Any>
        val finalInterceptor: BatchInterceptor<Any, Any> = if (existing != null) {
            CompositeBatchInterceptor(loggingInterceptor, existing)
        } else {
            loggingInterceptor
        }
        typedContainer.setBatchInterceptor(finalInterceptor)
    }

    private fun containsLoggingRecordInterceptor(interceptor: Any?): Boolean {
        if (interceptor == null) return false
        if (interceptor is KafkaListenerLoggingRecordInterceptor) return true
        if (interceptor is CompositeRecordInterceptor<*, *>) {
            val delegates = readCompositeDelegates(CompositeRecordInterceptor::class.java, interceptor)
            return delegates.any { containsLoggingRecordInterceptor(it) }
        }
        return false
    }

    private fun containsLoggingBatchInterceptor(interceptor: Any?): Boolean {
        if (interceptor == null) return false
        if (interceptor is KafkaListenerLoggingBatchInterceptor) return true
        if (interceptor is CompositeBatchInterceptor<*, *>) {
            val delegates = readCompositeDelegates(CompositeBatchInterceptor::class.java, interceptor)
            return delegates.any { containsLoggingBatchInterceptor(it) }
        }
        return false
    }

    private fun readCompositeDelegates(owner: Class<*>, composite: Any): Collection<*> {
        val field = ReflectionUtils.findField(owner, "delegates") ?: return emptyList<Any>()
        ReflectionUtils.makeAccessible(field)
        return (ReflectionUtils.getField(field, composite) as? Collection<*>) ?: emptyList<Any>()
    }

    private inner class LoggingContainerCustomizer(
        private val delegate: ContainerCustomizer<Any, Any, AbstractMessageListenerContainer<Any, Any>>?,
    ) : ContainerCustomizer<Any, Any, AbstractMessageListenerContainer<Any, Any>> {

        override fun configure(container: AbstractMessageListenerContainer<Any, Any>) {
            delegate?.configure(container)
            customizeContainer(container)
        }
    }
}
