package cc.miaooo.waves.eventing.flyway

import cc.miaooo.waves.eventing.dlt.DltArchiveProperties
import cc.miaooo.waves.eventing.ops.EventOpsProperties
import cc.miaooo.waves.eventing.ops.EventOpsServiceMetadata
import cc.miaooo.waves.eventing.outbox.OutboxProperties
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar

/**
 * `waves-eventing` Native Image 资源与反射提示：
 * - 确保 `OutboxSchemaMigrator` / `DltSchemaMigrator` 可在 Native Image 中加载 classpath 下的 Flyway SQL；
 * - 注册 Outbox / DLT 配置属性类供 Kotlin 反射绑定；
 * - 无条件注册 Kafka 基础序列化/反序列化器：GraalVM reachability metadata 1.0.23 将其挂在
 *   `typeReached: KafkaConsumer/Utils` 条件下，在 GraalVM CE 25.0.2 中 Spring Boot 启动期绑定
 *   `KafkaProperties`（`Class.forName`）早于该条件达成，会抛 `ClassNotFoundException`。
 */
class WavesEventingRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        hints.resources().registerPattern("db/migration/waves-eventing/**")
        val binding = BindingReflectionHintsRegistrar()
        binding.registerReflectionHints(
            hints.reflection(),
            OutboxProperties::class.java,
            DltArchiveProperties::class.java,
            EventOpsProperties::class.java,
            EventOpsServiceMetadata::class.java,
        )
        listOf(
            OutboxProperties::class.java,
            DltArchiveProperties::class.java,
            EventOpsProperties::class.java,
            EventOpsServiceMetadata::class.java,
        ).forEach { cls ->
            hints.reflection().registerType(
                cls,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_METHODS,
                MemberCategory.DECLARED_FIELDS,
            )
        }
        listOf(
            StringSerializer::class.java,
            StringDeserializer::class.java,
            ByteArraySerializer::class.java,
            ByteArrayDeserializer::class.java,
        ).forEach { cls ->
            hints.reflection().registerType(
                cls,
                MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            )
        }
    }
}
