package cc.miaooo.waves.settlement.config

import cc.miaooo.waves.settlement.security.SettlementPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class SettlementNativeConfigurationTest {

    @Test
    fun `provides all settlement permissions and registers reflection hints`() {
        val config = SettlementNativeConfiguration()
        assertThat(config.settlementPermissionProvider().permissions())
            .containsExactlyElementsOf(SettlementPermission.entries)

        val hints = RuntimeHints()
        SettlementRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(SettlementPermission::class.java)).accepts(hints)
    }
}
