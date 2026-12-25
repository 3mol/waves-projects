package cc.miaooo.waves.ordersync.config

import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import cc.miaooo.waves.ordersync.report.InventoryReportProperties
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
            InventoryReportProperties::class.java,
            InventoryReportProperties.MockProperties::class.java,
            InventoryReportProperties.AmazonProperties::class.java,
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
