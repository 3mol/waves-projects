package cc.miaooo.waves.transfer.config

import cc.miaooo.waves.transfer.security.TransferPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class TransferNativeConfigurationTest {

    @Test
    fun `provides all transfer permissions and registers reflection hints`() {
        val config = TransferNativeConfiguration()
        assertThat(config.transferPermissionProvider().permissions())
            .containsExactlyElementsOf(TransferPermission.entries)

        val hints = RuntimeHints()
        TransferRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(TransferPermission::class.java)).accepts(hints)
    }
}
