package cc.miaooo.waves.trade.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates
import org.springframework.boot.env.PropertiesPropertySourceLoader
import org.springframework.core.io.ClassPathResource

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

    @Test
    fun `decodes ops service-label from application properties without mojibake`() {
        val sources = PropertiesPropertySourceLoader()
            .load("application", ClassPathResource("application.properties"))
        assertThat(sources.first().getProperty("waves.eventing.ops.service-label")?.toString())
            .isEqualTo("交易服务")
    }
}
