package cc.miaooo.waves.ordersync.config

import cc.miaooo.waves.ordersync.impl.medusa.MedusaInventoryMode
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderDto
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderItemDto
import cc.miaooo.waves.ordersync.impl.medusa.MedusaOrderListResponse
import cc.miaooo.waves.ordersync.impl.medusa.MedusaSyncProperties
import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import cc.miaooo.waves.ordersync.report.AmazonInventoryReportProperties
import cc.miaooo.waves.ordersync.report.MockInventoryReportProperties
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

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
    }
}
