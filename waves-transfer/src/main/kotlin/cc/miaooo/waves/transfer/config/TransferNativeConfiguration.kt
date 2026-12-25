package cc.miaooo.waves.transfer.config

import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.transfer.security.TransferPermission
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-transfer` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [TransferRuntimeHints] 为权限枚举注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(TransferRuntimeHints::class)
class TransferNativeConfiguration {

    @Bean
    fun transferPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { TransferPermission.entries }
}

class TransferRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            TransferPermission::class.java,
        )
    }
}
