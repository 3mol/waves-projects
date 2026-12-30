package cc.miaooo.waves.trade.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class TradeNativeConfigurationTest {

    @Test
    fun `registers reflection hints for TradeFlywayProperties`() {
        val hints = RuntimeHints()
        TradeRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(
            RuntimeHintsPredicates.reflection()
                .onType(TradeFlywayProperties::class.java),
        ).accepts(hints)
    }
}
