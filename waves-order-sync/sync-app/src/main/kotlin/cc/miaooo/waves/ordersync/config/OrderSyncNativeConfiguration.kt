package cc.miaooo.waves.ordersync.config

import cc.miaooo.waves.common.security.BasePermissionProvider
import cc.miaooo.waves.ordersync.controller.SyncAdminController
import cc.miaooo.waves.ordersync.document.OrderDocumentSyncService
import cc.miaooo.waves.ordersync.document.ProductSyncService
import cc.miaooo.waves.ordersync.impl.medusa.MedusaInventoryMode
import cc.miaooo.waves.ordersync.impl.medusa.MedusaInventoryPusher
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderCancelPusher
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderDto
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderItemDto
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderListResponse
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderPuller
import cc.miaooo.waves.ordersync.impl.medusa.MedusaProductPuller
import cc.miaooo.waves.ordersync.impl.medusa.MedusaProductPusher
import cc.miaooo.waves.ordersync.impl.medusa.MedusaShopConfigResolver
import cc.miaooo.waves.ordersync.impl.medusa.MedusaSyncProperties
import cc.miaooo.waves.ordersync.impl.medusa.MedusaTrackingPusher
import cc.miaooo.waves.ordersync.impl.medusa.RestClientMedusaAdminClient
import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import cc.miaooo.waves.ordersync.publish.ProductPublishRecordStatus
import cc.miaooo.waves.ordersync.publish.ProductPublishService
import cc.miaooo.waves.ordersync.publish.dto.ProductPublishRecordResponse
import cc.miaooo.waves.ordersync.publish.dto.PublishMetadataResponse
import cc.miaooo.waves.ordersync.publish.entity.ProductPublishRecord
import cc.miaooo.waves.ordersync.report.AmazonInventoryReportProperties
import cc.miaooo.waves.ordersync.report.InventoryReportService
import cc.miaooo.waves.ordersync.report.MockInventoryReportProperties
import cc.miaooo.waves.ordersync.scheduler.SyncSchedulingConfig
import cc.miaooo.waves.ordersync.secret.LocalShopSecretConfigService
import cc.miaooo.waves.ordersync.secret.ShopSecretConfigChangedConsumer
import cc.miaooo.waves.ordersync.secret.entity.LocalShopSecretConfig
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.spi.ChannelCategoryOption
import cc.miaooo.waves.ordersync.spi.ChannelPublishMetadata
import cc.miaooo.waves.ordersync.spi.ChannelRegionOption
import cc.miaooo.waves.ordersync.spi.ChannelSalesChannelOption
import cc.miaooo.waves.ordersync.spi.ChannelShippingProfileOption
import cc.miaooo.waves.ordersync.spi.ChannelStockLocationOption
import cc.miaooo.waves.ordersync.writeback.OrderCancelWritebackService
import cc.miaooo.waves.ordersync.writeback.TrackingWritebackService
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints

/**
 * `waves-order-sync` Native Image 适配配置：
 * - 通过 [BasePermissionProvider] 显式提供权限枚举，避免 Native 下依赖运行时 classpath 扫描；
 * - 通过 [OrderSyncRuntimeHints] 为权限枚举与各平台配置/DTO 类注册反射绑定元数据。
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(OrderSyncRuntimeHints::class)
class OrderSyncNativeConfiguration {

    @Bean
    fun orderSyncPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { OrderSyncPermission.entries }
}

class OrderSyncRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val propertiesTypes = arrayOf(
            MockOrderProperties::class.java,
            MedusaSyncProperties::class.java,
            MedusaInventoryMode::class.java,
            MedusaOrderListResponse::class.java,
            MedusaOrderDto::class.java,
            MedusaOrderItemDto::class.java,
            MockInventoryReportProperties::class.java,
            AmazonInventoryReportProperties::class.java,
            LocalShopSecretConfig::class.java,
            ProductPublishRecord::class.java,
            ProductPublishRecordStatus::class.java,
            ProductPublishRecordResponse::class.java,
            PublishMetadataResponse::class.java,
            ChannelPublishMetadata::class.java,
            ChannelSalesChannelOption::class.java,
            ChannelShippingProfileOption::class.java,
            ChannelRegionOption::class.java,
            ChannelStockLocationOption::class.java,
            ChannelCategoryOption::class.java,
        )
        BindingReflectionHintsRegistrar().registerReflectionHints(
            hints.reflection(),
            OrderSyncPermission::class.java,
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
        // 多构造函数 Kotlin Spring Bean：kotlin-reflect 扫描全部构造函数参数名时需可见性与调用元数据，
        // 避免 Native Image 启动时抛出 KotlinReflectionInternalError (member = null)。
        val beanConstructorHintTypes = arrayOf(
            LocalShopSecretConfigService::class.java,
            ShopSecretConfigChangedConsumer::class.java,
            MedusaShopConfigResolver::class.java,
            RestClientMedusaAdminClient::class.java,
            MedusaOrderPuller::class.java,
            MedusaProductPuller::class.java,
            MedusaInventoryPusher::class.java,
            MedusaTrackingPusher::class.java,
            MedusaOrderCancelPusher::class.java,
            MedusaProductPusher::class.java,
            SyncAdminController::class.java,
            SyncSchedulingConfig::class.java,
            OrderDocumentSyncService::class.java,
            ProductSyncService::class.java,
            InventoryReportService::class.java,
            TrackingWritebackService::class.java,
            OrderCancelWritebackService::class.java,
            ProductPublishService::class.java,
        )
        beanConstructorHintTypes.forEach { cls ->
            hints.reflection().registerType(
                cls,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS,
            )
        }
    }
}
