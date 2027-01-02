package cc.miaooo.waves.common.security

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesOrderAbnormalReason
import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.GoodsListingChangedPayload
import cc.miaooo.waves.common.event.GoodsPublishCompleted
import cc.miaooo.waves.common.event.GoodsPublishCompletedPayload
import cc.miaooo.waves.common.event.GoodsPublishRequested
import cc.miaooo.waves.common.event.GoodsPublishRequestedPayload
import cc.miaooo.waves.common.event.HandedOverItemPayload
import cc.miaooo.waves.common.event.InventoryAvailableChanged
import cc.miaooo.waves.common.event.InventoryAvailableChangedPayload
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.event.InventoryCostChangedPayload
import cc.miaooo.waves.common.event.PlatformOrderItemPayload
import cc.miaooo.waves.common.event.PlatformOrderPayload
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.event.PlatformProductSynced
import cc.miaooo.waves.common.event.PlatformProductSyncedPayload
import cc.miaooo.waves.common.event.PublishChannelConfigPayload
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishPricePayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantPayload
import cc.miaooo.waves.common.event.PublishVariantResultPayload
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.event.PurchaseCostAdjustedPayload
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.common.event.SalesOrderCancelledPayload
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SalesOrderSkuMissing
import cc.miaooo.waves.common.event.SalesOrderSkuMissingPayload
import cc.miaooo.waves.common.event.SalesPackageHandedOver
import cc.miaooo.waves.common.event.SalesPackageHandedOverPayload
import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import cc.miaooo.waves.common.event.SellableInventoryReportRequestedPayload
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.event.ShopSecretConfigChangedPayload
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferCompletedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentBoxSnapshot
import cc.miaooo.waves.common.event.TransferFulfillmentCancelCause
import cc.miaooo.waves.common.event.TransferFulfillmentCancelled
import cc.miaooo.waves.common.event.TransferFulfillmentCancelledPayload
import cc.miaooo.waves.common.event.TransferFulfillmentCreated
import cc.miaooo.waves.common.event.TransferFulfillmentCreatedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentDelivered
import cc.miaooo.waves.common.event.TransferFulfillmentDeliveredPayload
import cc.miaooo.waves.common.event.TransferFulfillmentDispatched
import cc.miaooo.waves.common.event.TransferFulfillmentDispatchedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentMemberAdded
import cc.miaooo.waves.common.event.TransferFulfillmentMemberAddedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentOrderSnapshot
import cc.miaooo.waves.common.event.TransferFulfillmentPacked
import cc.miaooo.waves.common.event.TransferFulfillmentPackedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentTransported
import cc.miaooo.waves.common.event.TransferFulfillmentTransportedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.event.TransferOrderCancelled
import cc.miaooo.waves.common.event.TransferOrderCancelledPayload
import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.common.event.TransferOrderConfirmedPayload
import cc.miaooo.waves.common.event.TransferPlanCancelled
import cc.miaooo.waves.common.event.TransferPlanCancelledPayload
import cc.miaooo.waves.common.lock.LockFailPolicy
import cc.miaooo.waves.common.lock.WavesDistributedLockProperties
import cc.miaooo.waves.common.secret.AmazonPlatformSecret
import cc.miaooo.waves.common.secret.EbayPlatformSecret
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.common.secret.PlatformSecret
import cc.miaooo.waves.common.secret.ShopSecretConfig
import cc.miaooo.waves.common.secret.ShopSecretSnapshot
import cc.miaooo.waves.common.secret.ShopifyPlatformSecret
import cc.miaooo.waves.common.secret.WalmartPlatformSecret
import org.springframework.aot.hint.BindingReflectionHintsRegistrar
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.RuntimeHintsRegistrar
import org.springframework.aot.hint.TypeReference
import java.sql.Types

/**
 * `waves-common` 通用 Native Image 反射提示：
 * 注册内部认证令牌载荷、配置属性、权限元数据、统一响应信封与共享领域事件，避免 AOT/Native 下反射失败。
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
            WavesDistributedLockProperties::class.java,
            LockFailPolicy::class.java,
            // 共享领域事件与 Payload（Outbox / Kafka JSON 序列化）
            DomainEvent::class.java,
            GoodsListingChanged::class.java,
            GoodsListingChangedPayload::class.java,
            GoodsPublishRequested::class.java,
            GoodsPublishRequestedPayload::class.java,
            GoodsPublishCompleted::class.java,
            GoodsPublishCompletedPayload::class.java,
            PublishAction::class.java,
            SpuPublishStatus::class.java,
            PublishOptionPayload::class.java,
            PublishPricePayload::class.java,
            PublishChannelConfigPayload::class.java,
            PublishVariantPayload::class.java,
            PublishVariantResultPayload::class.java,
            PublishStepLog::class.java,
            InventoryAvailableChanged::class.java,
            InventoryAvailableChangedPayload::class.java,
            InventoryCostChanged::class.java,
            InventoryCostChangedPayload::class.java,
            PlatformOrderReceived::class.java,
            PlatformOrderPayload::class.java,
            PlatformOrderItemPayload::class.java,
            PlatformProductSynced::class.java,
            PlatformProductSyncedPayload::class.java,
            PurchaseCostAdjusted::class.java,
            PurchaseCostAdjustedPayload::class.java,
            PurchaseInboundSettlementRequested::class.java,
            PurchaseReturnSettlementRequested::class.java,
            SalesOrderAbnormalReason::class.java,
            SalesOrderCancelled::class.java,
            SalesOrderCancelledPayload::class.java,
            SalesOrderReceivableRequested::class.java,
            SalesOrderSkuMissing::class.java,
            SalesOrderSkuMissingPayload::class.java,
            SalesPackageHandedOver::class.java,
            SalesPackageHandedOverPayload::class.java,
            HandedOverItemPayload::class.java,
            SellableInventoryReportRequested::class.java,
            SellableInventoryReportRequestedPayload::class.java,
            SettlementAdjustmentRequested::class.java,
            SettlementItemPayload::class.java,
            ShipmentCompleted::class.java,
            ShipmentCompletedPayload::class.java,
            ShipmentBoxPayload::class.java,
            ShipmentFreightSettlementRequested::class.java,
            TransferCompleted::class.java,
            TransferCompletedPayload::class.java,
            TransferItemSnapshot::class.java,
            TransferFulfillmentCancelled::class.java,
            TransferFulfillmentCancelCause::class.java,
            TransferFulfillmentCancelledPayload::class.java,
            TransferFulfillmentCreated::class.java,
            TransferFulfillmentCreatedPayload::class.java,
            TransferFulfillmentDelivered::class.java,
            TransferFulfillmentDeliveredPayload::class.java,
            TransferFulfillmentDispatched::class.java,
            TransferFulfillmentDispatchedPayload::class.java,
            TransferFulfillmentMemberAdded::class.java,
            TransferFulfillmentMemberAddedPayload::class.java,
            TransferFulfillmentPacked::class.java,
            TransferFulfillmentPackedPayload::class.java,
            TransferFulfillmentBoxSnapshot::class.java,
            TransferFulfillmentTransported::class.java,
            TransferFulfillmentTransportedPayload::class.java,
            TransferFulfillmentOrderSnapshot::class.java,
            TransferOrderCancelled::class.java,
            TransferOrderCancelledPayload::class.java,
            TransferOrderConfirmed::class.java,
            TransferOrderConfirmedPayload::class.java,
            TransferPlanCancelled::class.java,
            TransferPlanCancelledPayload::class.java,
            // 店铺多态凭证配置与内部快照（REST / Jackson @JsonSubTypes 多态序列化）
            ShopSecretConfig::class.java,
            PlatformSecret::class.java,
            MedusaPlatformSecret::class.java,
            AmazonPlatformSecret::class.java,
            ShopifyPlatformSecret::class.java,
            EbayPlatformSecret::class.java,
            WalmartPlatformSecret::class.java,
            ShopSecretSnapshot::class.java,
            ShopSecretConfigChanged::class.java,
            ShopSecretConfigChangedPayload::class.java,
        )
        listOf(
            WavesAuthProperties::class.java,
            PermissionReportProperties::class.java,
            WavesDistributedLockProperties::class.java,
            LockFailPolicy::class.java,
            ShopSecretConfig::class.java,
            PlatformSecret::class.java,
            MedusaPlatformSecret::class.java,
            AmazonPlatformSecret::class.java,
            ShopifyPlatformSecret::class.java,
            EbayPlatformSecret::class.java,
            WalmartPlatformSecret::class.java,
            ShopSecretSnapshot::class.java,
            ShopSecretConfigChanged::class.java,
            ShopSecretConfigChangedPayload::class.java,
        ).forEach { cls ->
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
        // GraalVM reachability metadata 1.0.23 中 hibernate-core 6.6.0.Final 缺失 java.sql.Types 字段反射；
        // 统一在 waves-common 注册，保护全部 5 个 Native JPA 服务。
        hints.reflection().registerType(
            Types::class.java,
            MemberCategory.DECLARED_FIELDS,
        )
        // OpenFeign Capability.invoke 会通过 getClass().getMethods() 反射调用 enrich(...)。
        listOf(
            "feign.Capability",
            "feign.micrometer.MicrometerObservationCapability",
            "feign.micrometer.MicrometerCapability",
        ).forEach { typeName ->
            hints.reflection().registerType(
                TypeReference.of(typeName),
                MemberCategory.INVOKE_PUBLIC_METHODS,
            )
        }
        // GraalVM reachability metadata 1.1.21 将 Hibernate / Validator 的 JBoss Logging 实现类
        // 门控在 `typeReached: "<LoggerInterface>"` 下；GraalVM 25 中 `ldc XxxLogger.class` +
        // `Logger.getMessageLogger(...)` 不满足 typeReached，会导致运行期找不到 *_$logger 实现。
        // 统一通过 TypeReference 无条件注册（waves-common 不引入 Hibernate 编译期依赖）。
        listOf(
            "org.hibernate.boot.jaxb.JaxbLogger_\$logger",
            "org.hibernate.bytecode.enhance.spi.interceptor.BytecodeInterceptorLogging_\$logger",
            "org.hibernate.cache.spi.SecondLevelCacheLogger_\$logger",
            "org.hibernate.dialect.DialectLogging_\$logger",
            "org.hibernate.engine.jdbc.JdbcLogging_\$logger",
            "org.hibernate.engine.jdbc.batch.JdbcBatchLogging_\$logger",
            "org.hibernate.engine.jdbc.env.internal.LobCreationLogging_\$logger",
            "org.hibernate.internal.CoreMessageLogger_\$logger",
            "org.hibernate.internal.EntityManagerMessageLogger_\$logger",
            "org.hibernate.internal.log.ConnectionAccessLogger_\$logger",
            "org.hibernate.internal.log.ConnectionInfoLogger_\$logger",
            "org.hibernate.internal.log.DeprecationLogger_\$logger",
            "org.hibernate.internal.log.IncubationLogger_\$logger",
            "org.hibernate.internal.log.UrlMessageBundle_\$logger",
            "org.hibernate.metamodel.mapping.MappingModelCreationLogging_\$logger",
            "org.hibernate.query.QueryLogging_\$logger",
            "org.hibernate.query.hql.HqlLogging_\$logger",
            "org.hibernate.resource.beans.internal.BeansMessageLogger_\$logger",
            "org.hibernate.sql.ast.tree.SqlAstTreeLogger_\$logger",
            "org.hibernate.sql.exec.SqlExecLogger_\$logger",
            "org.hibernate.sql.results.LoadingLogger_\$logger",
            "org.hibernate.sql.results.ResultsLogger_\$logger",
            "org.hibernate.sql.results.graph.embeddable.EmbeddableLoadingLogger_\$logger",
            "org.hibernate.validator.internal.util.logging.Log_\$logger",
        ).forEach { typeName ->
            hints.reflection().registerType(
                TypeReference.of(typeName),
                MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS,
                MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            )
        }
        hints.reflection().registerType(
            TypeReference.of("org.hibernate.validator.internal.util.logging.Messages_\$bundle"),
            MemberCategory.DECLARED_FIELDS,
            MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
            MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS,
        )
    }
}
