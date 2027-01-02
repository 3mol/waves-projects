package cc.miaooo.waves.goods.config

import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.sourcing.dto.CreateSourcingJobRequest
import cc.miaooo.waves.goods.sourcing.dto.SourcingDraftDetailResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingImportResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaAssetDto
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
        assertThat(RuntimeHintsPredicates.reflection().onType(CreateSourcingJobRequest::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(SourcingDraftDetailResponse::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(SourcingImportResponse::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(SourcingMediaAssetDto::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.common.event.SourcingDraftImported::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.common.event.SourcingDraftImportedPayload::class.java)).accepts(hints)
    }
}
