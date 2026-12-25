package cc.miaooo.waves.logistics.config

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.logistics.security.LogisticsPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class LogisticsNativeConfigurationTest {

    @Test
    fun `provides all logistics permissions and registers event reflection hints`() {
        val config = LogisticsNativeConfiguration()
        assertThat(config.logisticsPermissionProvider().permissions())
            .containsExactlyElementsOf(LogisticsPermission.entries)

        val hints = RuntimeHints()
        LogisticsRuntimeHints().registerHints(hints, javaClass.classLoader)

        listOf(
            DomainEvent::class.java,
            ShipmentCompleted::class.java,
            ShipmentFreightSettlementRequested::class.java,
            LogisticsPermission::class.java,
        ).forEach { cls ->
            assertThat(RuntimeHintsPredicates.reflection().onType(cls)).accepts(hints)
        }
    }
}
