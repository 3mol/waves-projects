package cc.miaooo.waves.ordersync.controller

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import cc.miaooo.waves.ordersync.scheduler.SyncStats
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime

/**
 * #73 同步管理端点单测：手动 trigger 的「平台未注册返回 0」边界、
 * trigger 只返回实际投递成功数、status 暴露统计快照。
 */
@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class SyncAdminControllerTest {

    @Mock private lateinit var publisher: PlatformOrderPublisher

    private lateinit var stats: SyncStats

    private class StubSynchronizer(
        override val platform: SalesPlatform,
        private val orders: List<PlatformOrder>,
    ) : OrderSynchronizer {
        override val intervalMs: Long = 1000L
        var committedBatches: Int = 0
            private set
        override fun pull(): List<PlatformOrder> = orders
        override fun onBatchPublished(orders: List<PlatformOrder>) {
            committedBatches++
        }
    }

    private fun order(code: String) = PlatformOrder(
        salesOrderCode = code,
        platformOrderNo = code,
        salesPlatform = SalesPlatform.AMAZON,
        shopCode = "AMZ-US-1",
        items = listOf(PlatformOrderItem("PSKU-1", 1, BigDecimal.TEN)),
        placedAt = LocalDateTime.now(),
    )

    @BeforeEach
    fun setUp() {
        stats = SyncStats()
    }

    @Test
    @DisplayName("trigger：平台未注册同步器时返回 0，不抛异常")
    fun shouldReturnZeroWhenPlatformNotRegistered() {
        val controller = SyncAdminController(
            listOf(StubSynchronizer(SalesPlatform.AMAZON, listOf(order("SO-1")))),
            publisher,
            stats,
        )

        val response = controller.trigger(SalesPlatform.EBAY)

        assertThat(response.code).isEqualTo(200)
        assertThat(response.data).isEqualTo(0)
        Mockito.verifyNoInteractions(publisher)
    }

    @Test
    @DisplayName("trigger：手动触发返回本轮实际投递成功数")
    fun shouldReturnPublishedCountOnManualTrigger() {
        val orders = listOf(order("SO-1"), order("SO-2"), order("SO-3"))
        val amazon = StubSynchronizer(SalesPlatform.AMAZON, orders)
        Mockito.`when`(publisher.publishAll(orders)).thenReturn(2)
        val controller = SyncAdminController(listOf(amazon), publisher, stats)

        val response = controller.trigger(SalesPlatform.AMAZON)

        assertThat(response.data).isEqualTo(2)
        assertThat(amazon.committedBatches).isEqualTo(0)
    }

    @Test
    @DisplayName("trigger：全部投递成功时回调 onBatchPublished")
    fun shouldCommitCursorWhenAllOrdersPublished() {
        val orders = listOf(order("SO-1"), order("SO-2"))
        val amazon = StubSynchronizer(SalesPlatform.AMAZON, orders)
        Mockito.`when`(publisher.publishAll(orders)).thenReturn(2)
        val controller = SyncAdminController(listOf(amazon), publisher, stats)

        val response = controller.trigger(SalesPlatform.AMAZON)

        assertThat(response.data).isEqualTo(2)
        assertThat(amazon.committedBatches).isEqualTo(1)
    }

    @Test
    @DisplayName("trigger：同步器 pull 返回空列表时投递 0 条")
    fun shouldReturnZeroWhenNoNewOrders() {
        val amazon = StubSynchronizer(SalesPlatform.AMAZON, emptyList())
        Mockito.`when`(publisher.publishAll(emptyList())).thenReturn(0)
        val controller = SyncAdminController(listOf(amazon), publisher, stats)

        val response = controller.trigger(SalesPlatform.AMAZON)

        assertThat(response.data).isEqualTo(0)
    }

    @Test
    @DisplayName("status：返回各平台最近一轮统计快照")
    fun shouldExposeStatsSnapshot() {
        stats.record(
            SalesPlatform.AMAZON,
            pulled = 5, published = 4, failed = 1, elapsedMs = 12L,
            at = Instant.parse("2026-11-28T10:00:00Z"),
        )
        val controller = SyncAdminController(emptyList(), publisher, stats)

        val response = controller.status()

        assertThat(response.code).isEqualTo(200)
        val snap = response.data!!.getValue(SalesPlatform.AMAZON)
        assertThat(snap.pulled).isEqualTo(5)
        assertThat(snap.published).isEqualTo(4)
        assertThat(snap.failed).isEqualTo(1)
    }
}
