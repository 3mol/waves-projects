package cc.miaooo.waves.goods.config

import cc.miaooo.waves.goods.security.GoodsPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class GoodsNativeConfigurationTest {

    @Test
    fun `provides all goods permissions and registers reflection hints`() {
        val config = GoodsNativeConfiguration()
        assertThat(config.goodsPermissionProvider().permissions())
            .containsExactlyElementsOf(GoodsPermission.entries)

        val hints = RuntimeHints()
        GoodsRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(GoodsPermission::class.java)).accepts(hints)
    }
}
