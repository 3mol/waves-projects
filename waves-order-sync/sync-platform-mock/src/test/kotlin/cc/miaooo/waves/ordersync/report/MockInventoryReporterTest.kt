package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.PushInventoryCommand
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class MockInventoryReporterTest {

    @Test
    fun `stores filters clears and respects failPlatformSkus`() {
        val props = MockInventoryReportProperties(enabled = true, failPlatformSkus = listOf("BAD-SKU"))
        val clock = Clock.fixed(Instant.parse("2026-12-26T00:00:00Z"), ZoneOffset.UTC)
        val reporter = MockInventoryReporter(props, clock)

        assertThat(reporter.platform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(reporter.enabled).isTrue()
        assertThat(reporter.supports(SalesPlatform.AMAZON, "AMZ")).isTrue()

        val receipt = reporter.pushInventory(
            PushInventoryCommand("req-1", "wavesshop", "GOOD-SKU", "SKU-1", SalesPlatform.AMAZON, 12, 3L, false),
        )
        assertThat(receipt.adapterName).isEqualTo("MockInventoryReporter")
        assertThat(receipt.externalRequestId).isEqualTo("MOCK-REP-req-1")

        assertThat(reporter.listStocks("WAVESSHOP", "GOOD-SKU")).hasSize(1)
        assertThat(reporter.listStocks("OTHER", null)).isEmpty()

        assertThatThrownBy {
            reporter.pushInventory(
                PushInventoryCommand("req-2", "WAVESSHOP", "BAD-SKU", "SKU-2", SalesPlatform.INDEPENDENT, 5, 1L, false),
            )
        }.isInstanceOf(IllegalStateException::class.java)

        reporter.clear()
        assertThat(reporter.listStocks()).isEmpty()
    }
}
