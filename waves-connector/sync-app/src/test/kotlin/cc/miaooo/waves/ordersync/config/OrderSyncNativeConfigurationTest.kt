package cc.miaooo.waves.ordersync.config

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
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates
import org.springframework.boot.env.PropertiesPropertySourceLoader
import org.springframework.core.io.ClassPathResource

class OrderSyncNativeConfigurationTest {

    @Test
    fun `provides all order-sync permissions and registers reflection hints`() {
        val config = OrderSyncNativeConfiguration()
        assertThat(config.orderSyncPermissionProvider().permissions())
            .containsExactlyElementsOf(OrderSyncPermission.entries)

        val hints = RuntimeHints()
        OrderSyncRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(OrderSyncPermission::class.java)).accepts(hints)
        listOf(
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
        ).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_METHODS,
                        MemberCategory.DECLARED_FIELDS,
                    ),
            ).accepts(hints)
        }
        listOf(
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
        ).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS,
                    ),
            ).accepts(hints)
        }
    }

    @Test
    fun `decodes ops service-label from application properties without mojibake`() {
        val sources = PropertiesPropertySourceLoader()
            .load("application", ClassPathResource("application.properties"))
        assertThat(sources.first().getProperty("waves.eventing.ops.service-label")?.toString())
            .isEqualTo("平台连接器")
    }
}
