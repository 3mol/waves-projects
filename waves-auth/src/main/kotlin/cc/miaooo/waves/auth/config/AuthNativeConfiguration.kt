package cc.miaooo.waves.auth.config

import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.security.IamPermission
import cc.miaooo.waves.auth.session.AuthBootstrapProperties
import cc.miaooo.waves.auth.session.AuthSessionProperties
import cc.miaooo.waves.auth.session.SessionRecord
import cc.miaooo.waves.auth.session.UserAuthzSnapshot
import cc.miaooo.waves.common.security.BasePermissionProvider
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-auth` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [AuthRuntimeHints] 为权限枚举、配置属性与 Redis 会话 JSON 载荷注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(AuthRuntimeHints::class)
class AuthNativeConfiguration {

    @Bean
    fun authPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { IamPermission.entries }
}

class AuthRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val propertiesTypes = arrayOf(
            AuthSessionProperties::class.java,
            AuthBootstrapProperties::class.java,
        )
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            IamPermission::class.java,
            SessionRecord::class.java,
            UserAuthzSnapshot::class.java,
            UserStatus::class.java,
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
    }
}
