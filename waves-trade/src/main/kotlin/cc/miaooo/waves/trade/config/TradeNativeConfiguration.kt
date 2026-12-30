package cc.miaooo.waves.trade.config

import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-trade` 启动壳专属 Native Image 适配配置：
 * `goods` 与 `order` 领域权限枚举及 DTO 提示已随各自 `*NativeConfiguration` 组件扫描生效；
 * `java.sql.Types` 字段反射提示已下沉至 `WavesCommonRuntimeHints`。
 * 此处补充聚合启动壳的 [TradeFlywayProperties] 反射绑定提示。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(TradeRuntimeHints::class)
class TradeNativeConfiguration

class TradeRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val propertiesClass = TradeFlywayProperties::class.java
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            propertiesClass,
        )
        hints.reflection().registerType(
            propertiesClass,
            MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            MemberCategory.INVOKE_DECLARED_METHODS,
            MemberCategory.DECLARED_FIELDS,
        )
    }
}
