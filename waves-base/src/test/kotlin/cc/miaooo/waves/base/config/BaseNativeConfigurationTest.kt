package cc.miaooo.waves.base.config

import cc.miaooo.waves.base.security.BaseDomainPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class BaseNativeConfigurationTest {

    @Test
    fun `provides all base permissions and registers reflection hints`() {
        val config = BaseNativeConfiguration()
        assertThat(config.basePermissionProvider().permissions())
            .containsExactlyElementsOf(BaseDomainPermission.entries)

        val hints = RuntimeHints()
        BaseRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(BaseDomainPermission::class.java)).accepts(hints)
    }
}
