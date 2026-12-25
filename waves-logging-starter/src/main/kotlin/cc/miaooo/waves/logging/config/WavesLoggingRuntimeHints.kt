package cc.miaooo.waves.logging.config

import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.aot.hint.TypeReference

/**
 * `waves-logging-starter` Native Image 反射提示：
 * - 注册 [WavesLoggingProperties] 及其嵌套配置类，避免 kotlin-reflect 绑定失败；
 * - 注册 Kafka 监听日志后置处理器与目标解析器通过反射读取的字段所属类。
 */
class WavesLoggingRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val types = arrayOf(
            WavesLoggingProperties::class.java,
            WavesLoggingProperties.HttpLoggingProperties::class.java,
            WavesLoggingProperties.KafkaLoggingProperties::class.java,
        )
        BindingReflectionHintsRegistrar().registerReflectionHints(hints.reflection(), *types)
        types.forEach { cls ->
            hints.reflection().registerType(
                cls,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_METHODS,
                MemberCategory.DECLARED_FIELDS,
            )
        }
        listOf(
            "org.springframework.kafka.config.AbstractKafkaListenerContainerFactory",
            "org.springframework.kafka.listener.AbstractMessageListenerContainer",
            "org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter",
            "org.springframework.kafka.listener.adapter.HandlerAdapter",
        ).forEach { typeName ->
            hints.reflection().registerType(
                TypeReference.of(typeName),
                MemberCategory.DECLARED_FIELDS,
            )
        }
    }
}
