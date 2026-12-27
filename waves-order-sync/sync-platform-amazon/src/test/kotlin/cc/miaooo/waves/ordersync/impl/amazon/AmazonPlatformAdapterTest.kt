package cc.miaooo.waves.ordersync.impl.amazon

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.report.AmazonInventoryReportProperties
import cc.miaooo.waves.ordersync.report.AmazonInventoryReporter
import cc.miaooo.waves.ordersync.spi.PushInventoryCommand
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class AmazonPlatformAdapterTest {

    @Test
    fun `amazon placeholder adapters report metadata and disabled defaults`() {
        val sync = AmazonOrderSynchronizer()
        assertThat(sync.platform).isEqualTo(SalesPlatform.AMAZON)
        assertThat(sync.enabled).isFalse()
        assertThat(sync.intervalMs).isEqualTo(60_000L)
        assertThat(sync.pull()).isEmpty()

        val props = AmazonInventoryReportProperties(enabled = false)
        val reporter = AmazonInventoryReporter(props)
        assertThat(reporter.platform).isEqualTo(SalesPlatform.AMAZON)
        assertThat(reporter.enabled).isFalse()
        assertThat(reporter.adapterName).isEqualTo("AmazonInventoryReporter")
        assertThat(reporter.supports(SalesPlatform.AMAZON, "AMZ-US")).isTrue()
        assertThat(reporter.supports(SalesPlatform.INDEPENDENT, "MEDUSA")).isFalse()

        props.enabled = true
        assertThat(reporter.enabled).isTrue()
        assertThatThrownBy {
            reporter.pushInventory(
                PushInventoryCommand("req-1", "AMZ-US", "PSKU-1", "SKU-1", SalesPlatform.AMAZON, 10, 1L, false),
            )
        }.isInstanceOf(UnsupportedOperationException::class.java)
    }
}
