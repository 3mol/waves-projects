package cc.miaooo.waves.logging.kafka

import org.springframework.kafka.listener.AbstractMessageListenerContainer
import org.springframework.kafka.listener.BatchMessageListener
import org.springframework.kafka.listener.DelegatingMessageListener
import org.springframework.kafka.listener.adapter.HandlerAdapter
import org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter
import org.springframework.messaging.handler.invocation.InvocableHandlerMethod
import org.springframework.util.ClassUtils
import org.springframework.util.ReflectionUtils
import java.util.Collections
import java.util.IdentityHashMap

/**
 * 解析出的 Kafka 监听器目标元数据，用于保证日志打印在目标 Listener 类上而非 starter 内部类。
 */
data class KafkaListenerTarget(
    val targetClass: Class<*>,
    val staticMethodName: String?,
    val handlerAdapter: HandlerAdapter?,
) {
    fun resolveHandlerName(payload: Any?): String {
        if (!staticMethodName.isNullOrBlank()) {
            return "${targetClass.simpleName}#$staticMethodName"
        }
        val adapter = handlerAdapter
        if (adapter != null && payload != null) {
            val genericName = runCatching { adapter.getMethodAsString(payload) }.getOrNull()
            val methodName = extractSimpleMethodName(genericName)
            if (!methodName.isNullOrBlank()) {
                return "${targetClass.simpleName}#$methodName"
            }
        }
        return targetClass.simpleName
    }

    companion object {
        internal fun extractSimpleMethodName(genericSignature: String?): String? {
            if (genericSignature.isNullOrBlank() || genericSignature == "no match") return null
            val beforeParen = genericSignature.substringBefore('(').trim()
            val qualifiedName = beforeParen.substringAfterLast(' ').trim()
            val methodName = qualifiedName.substringAfterLast('.').trim()
            return methodName.takeIf { it.isNotEmpty() }
        }
    }
}

/**
 * 从 [AbstractMessageListenerContainer] 中拆包 [DelegatingMessageListener] 与
 * [MessagingMessageListenerAdapter]，还原真实业务 Listener 类与处理方法名。
 */
object KafkaListenerTargetResolver {

    fun resolve(container: AbstractMessageListenerContainer<*, *>): KafkaListenerTarget? {
        val listener = unwrapMessageListener(container.containerProperties.messageListener) ?: return null
        if (listener is MessagingMessageListenerAdapter<*, *>) {
            val handlerAdapter = readField(MessagingMessageListenerAdapter::class.java, listener, "handlerMethod")
                as? HandlerAdapter
            val bean = readField(MessagingMessageListenerAdapter::class.java, listener, "bean")
                ?: handlerAdapter?.let { runCatching { it.bean }.getOrNull() }
            val targetClass = bean?.let { ClassUtils.getUserClass(it.javaClass) }
                ?: ClassUtils.getUserClass(listener.javaClass)
            val invokerMethod = handlerAdapter?.let {
                readField(HandlerAdapter::class.java, it, "invokerHandlerMethod") as? InvocableHandlerMethod
            }
            val staticMethodName = invokerMethod?.method?.name
            return KafkaListenerTarget(
                targetClass = targetClass,
                staticMethodName = staticMethodName,
                handlerAdapter = handlerAdapter,
            )
        }
        return KafkaListenerTarget(
            targetClass = ClassUtils.getUserClass(listener.javaClass),
            staticMethodName = "onMessage",
            handlerAdapter = null,
        )
    }

    fun isBatchListener(container: AbstractMessageListenerContainer<*, *>): Boolean {
        val listener = unwrapMessageListener(container.containerProperties.messageListener) ?: return false
        return listener is BatchMessageListener<*, *>
    }

    internal fun unwrapMessageListener(rawListener: Any?): Any? {
        var current: Any? = rawListener ?: return null
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        while (current is DelegatingMessageListener<*> && visited.add(current)) {
            current = current.delegate
        }
        return current
    }

    internal fun readField(ownerClass: Class<*>, target: Any, fieldName: String): Any? {
        val field = ReflectionUtils.findField(ownerClass, fieldName) ?: return null
        ReflectionUtils.makeAccessible(field)
        return ReflectionUtils.getField(field, target)
    }
}
