package cc.miaooo.waves.supplychain.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class SupplyChainNativeConfigurationTest {

    @Test
    fun `registers reflection hints for SupplyChainFlywayProperties`() {
        val hints = RuntimeHints()
        SupplyChainRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(
            RuntimeHintsPredicates.reflection()
                .onType(SupplyChainFlywayProperties::class.java),
        ).accepts(hints)
    }
}
