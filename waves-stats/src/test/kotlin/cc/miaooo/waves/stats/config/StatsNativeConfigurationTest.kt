package cc.miaooo.waves.stats.config

import cc.miaooo.waves.stats.dto.StatsFulfillmentResponse
import cc.miaooo.waves.stats.dto.StatsInventoryValuationResponse
import cc.miaooo.waves.stats.dto.StatsOverviewResponse
import cc.miaooo.waves.stats.dto.StatsTrendsResponse
import cc.miaooo.waves.stats.fact.CostMovementFact
import cc.miaooo.waves.stats.fact.SalesOrderFact
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.security.StatsPermission
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates
import java.time.LocalDate

class StatsNativeConfigurationTest {

    @Test
    fun `provides all stats permissions and registers reflection hints`() {
        val config = StatsNativeConfiguration()
        assertThat(config.statsPermissionProvider().permissions())
            .containsExactlyElementsOf(StatsPermission.entries)

        val hints = RuntimeHints()
        StatsRuntimeHints().registerHints(hints, javaClass.classLoader)

        listOf(
            StatsPermission::class.java,
            StatsFactEvent::class.java,
            SalesOrderFact::class.java,
            CostMovementFact::class.java,
            StatsOverviewResponse::class.java,
            StatsTrendsResponse::class.java,
            StatsInventoryValuationResponse::class.java,
            StatsFulfillmentResponse::class.java,
            Array<LocalDate>::class.java,
        ).forEach { cls ->
            assertThat(RuntimeHintsPredicates.reflection().onType(cls)).accepts(hints)
        }
    }
}
