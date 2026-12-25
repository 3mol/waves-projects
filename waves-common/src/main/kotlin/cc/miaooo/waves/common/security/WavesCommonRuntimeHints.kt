package cc.miaooo.waves.common.security

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.aot.hint.TypeReference

/**
 * `waves-common` 通用 Native Image 反射提示：
 * 注册内部认证令牌载荷、配置属性、权限元数据与统一响应信封，避免 AOT/Native 下反射失败。
 */
class WavesCommonRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val binding = BindingReflectionHintsRegistrar()
        binding.registerReflectionHints(
            hints.reflection(),
            AuthPrincipal::class.java,
            PrincipalType::class.java,
            PermissionMetadata::class.java,
            ResponseDto::class.java,
            PageResponse::class.java,
            WavesAuthProperties::class.java,
            PermissionReportProperties::class.java,
        )
        listOf(WavesAuthProperties::class.java, PermissionReportProperties::class.java).forEach { cls ->
            hints.reflection().registerType(
                cls,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_METHODS,
                MemberCategory.DECLARED_FIELDS,
            )
        }
        // jackson-module-kotlin 序列化空集合时会经 kotlin-reflect 检查 Kotlin 单例集合类型；
        // graalvm-reachability-metadata 仅覆盖 kotlin-stdlib 1.7.10，需显式注册避免 Unresolved class。
        listOf(
            "kotlin.collections.EmptyList",
            "kotlin.collections.EmptySet",
            "kotlin.collections.EmptyMap",
        ).forEach { typeName ->
            hints.reflection().registerType(
                TypeReference.of(typeName),
                MemberCategory.DECLARED_FIELDS,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_METHODS,
                MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS,
                MemberCategory.INTROSPECT_DECLARED_METHODS,
            )
        }
        // GraalVM 25 严格反射检查下，Tomcat IntrospectionUtils 会反射调用协议栈属性方法。
        listOf(
            "org.apache.coyote.AbstractProtocol",
            "org.apache.coyote.http11.AbstractHttp11Protocol",
            "org.apache.coyote.http11.AbstractHttp11JsseProtocol",
            "org.apache.coyote.http11.Http11NioProtocol",
        ).forEach { typeName ->
            hints.reflection().registerType(
                TypeReference.of(typeName),
                MemberCategory.INVOKE_PUBLIC_METHODS,
            )
        }
        // kotlin-reflect Java8ParameterNamesLoader 会反射查询 Executable#getParameters / Parameter#getName。
        hints.reflection().registerType(
            java.lang.reflect.Executable::class.java,
            MemberCategory.INVOKE_PUBLIC_METHODS,
        )
        hints.reflection().registerType(
            java.lang.reflect.Parameter::class.java,
            MemberCategory.INVOKE_PUBLIC_METHODS,
        )
        // Micrometer / Actuator 监控连接池时会反射读取 HikariDataSource#pool 字段。
        hints.reflection().registerType(
            TypeReference.of("com.zaxxer.hikari.HikariDataSource"),
            MemberCategory.DECLARED_FIELDS,
        )
    }
}
