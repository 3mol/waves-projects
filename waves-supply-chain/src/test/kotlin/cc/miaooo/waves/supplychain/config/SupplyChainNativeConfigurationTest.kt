package cc.miaooo.waves.supplychain.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates
import org.springframework.boot.env.PropertiesPropertySourceLoader
import org.springframework.core.io.ClassPathResource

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

    @Test
    fun `decodes ops service-label from application properties without mojibake`() {
        val sources = PropertiesPropertySourceLoader()
            .load("application", ClassPathResource("application.properties"))
        assertThat(sources.first().getProperty("waves.eventing.ops.service-label")?.toString())
            .isEqualTo("供应链服务")
    }
}
