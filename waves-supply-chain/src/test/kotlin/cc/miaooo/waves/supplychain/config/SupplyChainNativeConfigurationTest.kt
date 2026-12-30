package cc.miaooo.waves.supplychain.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates
import java.sql.Types

class SupplyChainNativeConfigurationTest {

    @Test
    fun `registers reflection hints for SupplyChainFlywayProperties and java sql Types`() {
        val hints = RuntimeHints()
        SupplyChainRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(
            RuntimeHintsPredicates.reflection()
                .onType(SupplyChainFlywayProperties::class.java),
        ).accepts(hints)
        assertThat(
            RuntimeHintsPredicates.reflection()
                .onType(Types::class.java)
                .withMemberCategories(MemberCategory.DECLARED_FIELDS),
        ).accepts(hints)
    }
}
