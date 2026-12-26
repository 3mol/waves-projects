package cc.miaooo.waves.ordersync.scheduler

import cc.miaooo.waves.common.enum.SalesPlatform
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SyncStatsTest {

    @Test
    fun `record overwrites previous snapshot per platform`() {
        val stats = SyncStats()

        stats.record(SalesPlatform.AMAZON, pulled = 5, published = 5, failed = 0, elapsedMs = 10L)
        stats.record(SalesPlatform.AMAZON, pulled = 3, published = 2, failed = 1, elapsedMs = 20L)

        val snap = stats.snapshot()[SalesPlatform.AMAZON]!!
        assertThat(snap.pulled).isEqualTo(3)
        assertThat(snap.published).isEqualTo(2)
        assertThat(snap.failed).isEqualTo(1)
    }

    @Test
    fun `snapshot is a copy`() {
        val stats = SyncStats()
        stats.record(SalesPlatform.SHOPIFY, pulled = 1, published = 1, failed = 0, elapsedMs = 1L)

        val first = stats.snapshot()
        stats.record(SalesPlatform.SHOPIFY, pulled = 2, published = 2, failed = 0, elapsedMs = 1L)

        assertThat(first[SalesPlatform.SHOPIFY]!!.pulled).isEqualTo(1)
    }
}
