package cc.miaooo.waves.purchase.config

import cc.miaooo.waves.purchase.security.PurchasePermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class PurchaseNativeConfigurationTest {

    @Test
    fun `provides all purchase permissions and registers reflection hints`() {
        val config = PurchaseNativeConfiguration()
        assertThat(config.purchasePermissionProvider().permissions())
            .containsExactlyElementsOf(PurchasePermission.entries)

        val hints = RuntimeHints()
        PurchaseRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(PurchasePermission::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.common.event.SourcingDraftImported::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.common.event.SalesOrderCancelled::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(PurchaseDraftPoolProperties::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.purchase.dto.SkuSupplierResponse::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusRequest::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.purchase.dto.PurchaseDraftConfirmPreviewResponse::class.java)).accepts(hints)
        assertThat(RuntimeHintsPredicates.reflection().onType(cc.miaooo.waves.purchase.dto.ConfirmPurchaseDraftRequest::class.java)).accepts(hints)
    }
}
