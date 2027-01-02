package cc.miaooo.waves.inventory.config

import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.service.ChannelInventoryRecalcWorker
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-inventory` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [InventoryRuntimeHints] 为权限枚举与配置属性类注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(InventoryRuntimeHints::class)
class InventoryNativeConfiguration {

    @Bean
    fun inventoryPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { InventoryPermission.entries }
}

class InventoryRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val propertiesTypes = arrayOf(
            ChannelInventoryProperties::class.java,
            ChannelInventoryProperties.ReconcileProperties::class.java,
        )
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            InventoryPermission::class.java,
            *propertiesTypes,
        )
        propertiesTypes.forEach { cls ->
            hints.reflection().registerType(
                cls,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_METHODS,
                MemberCategory.DECLARED_FIELDS,
            )
        }
        // ChannelInventoryRecalcWorker 含多构造函数，显式注册避免 Native Image 下 KotlinReflectionInternalError
        hints.reflection().registerType(
            ChannelInventoryRecalcWorker::class.java,
            MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS,
        )
    }
}
