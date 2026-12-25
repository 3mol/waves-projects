package cc.miaooo.waves.purchase.config

import cc.miaooo.waves.purchase.security.PurchasePermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class PurchaseNativeConfigurationTest {

    @Test
    fun `provides all purchase permissions and registers reflection hints`() {
        val config = PurchaseNativeConfiguration()
        assertThat(config.purchasePermissionProvider().permissions())
            .containsExactlyElementsOf(PurchasePermission.entries)

        val hints = RuntimeHints()
        PurchaseRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(PurchasePermission::class.java)).accepts(hints)
    }
}
