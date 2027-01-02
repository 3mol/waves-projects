package cc.miaooo.waves.inventory.config

import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.service.ChannelInventoryRecalcWorker
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class InventoryNativeConfigurationTest {

    @Test
    fun `provides all inventory permissions and registers reflection hints`() {
        val config = InventoryNativeConfiguration()
        assertThat(config.inventoryPermissionProvider().permissions())
            .containsExactlyElementsOf(InventoryPermission.entries)

        val hints = RuntimeHints()
        InventoryRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(RuntimeHintsPredicates.reflection().onType(InventoryPermission::class.java)).accepts(hints)
        listOf(
            ChannelInventoryProperties::class.java,
            ChannelInventoryProperties.ReconcileProperties::class.java,
        ).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_METHODS,
                        MemberCategory.DECLARED_FIELDS,
                    ),
            ).accepts(hints)
        }
        assertThat(
            RuntimeHintsPredicates.reflection().onType(ChannelInventoryRecalcWorker::class.java)
                .withMemberCategories(
                    MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                    MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS,
                ),
        ).accepts(hints)
    }
}
