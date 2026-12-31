package cc.miaooo.waves.logistics.config

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.logistics.security.LogisticsPermission
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-logistics` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [LogisticsRuntimeHints] 为 Outbox / Kafka 领域事件与权限枚举注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(LogisticsRuntimeHints::class)
class LogisticsNativeConfiguration {

    @Bean
    fun logisticsPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { LogisticsPermission.entries }
}

class LogisticsRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val binding = BindingReflectionHintsRegistrar()
        binding.registerReflectionHints(
            hints.reflection(),
            DomainEvent::class.java,
            ShipmentCompleted::class.java,
            ShipmentCompletedPayload::class.java,
            ShipmentBoxPayload::class.java,
            TransferItemSnapshot::class.java,
            ShipmentFreightSettlementRequested::class.java,
            SettlementItemPayload::class.java,
            LogisticsPermission::class.java,
        )
    }
}
