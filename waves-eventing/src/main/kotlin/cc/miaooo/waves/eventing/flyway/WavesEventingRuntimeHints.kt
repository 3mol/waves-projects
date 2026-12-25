package cc.miaooo.waves.eventing.flyway

import cc.miaooo.waves.eventing.dlt.DltArchiveProperties
import cc.miaooo.waves.eventing.outbox.OutboxProperties
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar

/**
 * `waves-eventing` Native Image 资源与反射提示：
 * - 确保 `OutboxSchemaMigrator` / `DltSchemaMigrator` 可在 Native Image 中加载 classpath 下的 Flyway SQL；
 * - 注册 Outbox / DLT 配置属性类供 Kotlin 反射绑定。
 */
class WavesEventingRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        hints.resources().registerPattern("db/migration/waves-eventing/**")
        val binding = BindingReflectionHintsRegistrar()
        binding.registerReflectionHints(
            hints.reflection(),
            OutboxProperties::class.java,
            DltArchiveProperties::class.java,
        )
        listOf(OutboxProperties::class.java, DltArchiveProperties::class.java).forEach { cls ->
            hints.reflection().registerType(
                cls,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_METHODS,
                MemberCategory.DECLARED_FIELDS,
            )
        }
    }
}
