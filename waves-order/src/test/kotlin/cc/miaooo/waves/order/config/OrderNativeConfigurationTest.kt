package cc.miaooo.waves.order.config

import cc.miaooo.waves.order.security.OrderPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class OrderNativeConfigurationTest {

    @Test
    fun `provides all order permissions and registers reflection hints`() {
        val config = OrderNativeConfiguration()
        assertThat(config.orderPermissionProvider().permissions())
            .containsExactlyElementsOf(OrderPermission.entries)

        val hints = RuntimeHints()
        OrderRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(OrderPermission::class.java)).accepts(hints)
    }
}
