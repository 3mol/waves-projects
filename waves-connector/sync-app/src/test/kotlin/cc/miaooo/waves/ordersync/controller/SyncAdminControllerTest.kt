package cc.miaooo.waves.ordersync.controller

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
import cc.miaooo.waves.ordersync.document.OrderDocumentSyncService
import cc.miaooo.waves.ordersync.document.ProductSyncService
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import cc.miaooo.waves.ordersync.scheduler.SyncStats
import cc.miaooo.waves.ordersync.spi.PlatformInventoryPusher
import cc.miaooo.waves.ordersync.spi.PlatformOrderCancelPusher
import cc.miaooo.waves.ordersync.spi.PlatformOrderPuller
import cc.miaooo.waves.ordersync.spi.PlatformProductPuller
import cc.miaooo.waves.ordersync.spi.PlatformProductPusher
import cc.miaooo.waves.ordersync.spi.PlatformTrackingPusher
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

    @Test
    @DisplayName("capabilities 与 triggerProducts / trigger(orderPuller)：汇总适配器能力并委派文档同步")
    fun shouldExposeCapabilitiesAndDelegateDocumentSync() {
        val orderPuller = Mockito.mock(PlatformOrderPuller::class.java)
        Mockito.`when`(orderPuller.adapterName).thenReturn("medusa-orders")
        Mockito.`when`(orderPuller.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(orderPuller.shopCode).thenReturn("MEDUSA")
        Mockito.`when`(orderPuller.enabled).thenReturn(true)

        val productPuller = Mockito.mock(PlatformProductPuller::class.java)
        Mockito.`when`(productPuller.adapterName).thenReturn("medusa-products")
        Mockito.`when`(productPuller.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(productPuller.shopCode).thenReturn("MEDUSA")
        Mockito.`when`(productPuller.enabled).thenReturn(true)

        val pusher = Mockito.mock(PlatformInventoryPusher::class.java)
        Mockito.`when`(pusher.adapterName).thenReturn("medusa-inv")
        Mockito.`when`(pusher.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(pusher.shopCode).thenReturn("MEDUSA")
        Mockito.`when`(pusher.enabled).thenReturn(false)

        val trackingPusher = Mockito.mock(PlatformTrackingPusher::class.java)
        Mockito.`when`(trackingPusher.adapterName).thenReturn("medusa-tracking")
        Mockito.`when`(trackingPusher.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(trackingPusher.shopCode).thenReturn("MEDUSA")
        Mockito.`when`(trackingPusher.enabled).thenReturn(true)

        val cancelPusher = Mockito.mock(PlatformOrderCancelPusher::class.java)
        Mockito.`when`(cancelPusher.adapterName).thenReturn("medusa-cancel")
        Mockito.`when`(cancelPusher.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(cancelPusher.shopCode).thenReturn("MEDUSA")
        Mockito.`when`(cancelPusher.enabled).thenReturn(true)

        val productPusher = Mockito.mock(PlatformProductPusher::class.java)
        Mockito.`when`(productPusher.adapterName).thenReturn("medusa-product-pusher")
        Mockito.`when`(productPusher.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(productPusher.shopCode).thenReturn("MEDUSA")
        Mockito.`when`(productPusher.enabled).thenReturn(true)

        val orderDocSvc = Mockito.mock(OrderDocumentSyncService::class.java)
        val prodDocSvc = Mockito.mock(ProductSyncService::class.java)
        Mockito.`when`(orderDocSvc.syncOnce(orderPuller)).thenReturn(3)
        Mockito.`when`(prodDocSvc.syncOnce(productPuller)).thenReturn(7)

        val controller = SyncAdminController(
            synchronizers = listOf(StubSynchronizer(SalesPlatform.AMAZON, emptyList())),
            publisher = publisher,
            stats = stats,
            orderPullers = listOf(orderPuller),
            productPullers = listOf(productPuller),
            inventoryPushers = listOf(pusher),
            trackingPushers = listOf(trackingPusher),
            orderCancelPushers = listOf(cancelPusher),
            orderDocumentSyncService = orderDocSvc,
            productSyncService = prodDocSvc,
            productPushers = listOf(productPusher),
        )

        val caps = controller.capabilities().data!!
        assertThat(caps).hasSize(7)
        assertThat(caps.map { it.capability }).contains(
            "PULL_PRODUCTS",
            "PULL_ORDERS",
            "PUSH_SELLABLE_STOCK",
            "PUSH_TRACKING",
            "PUSH_ORDER_CANCEL",
            "PUSH_PRODUCTS",
        )
        assertThat(caps.filter { it.platform == SalesPlatform.INDEPENDENT }.map { it.shopCode })
            .allMatch { it == "MEDUSA" }
        assertThat(controller.trigger(SalesPlatform.INDEPENDENT).data).isEqualTo(3)
        assertThat(controller.triggerProducts().data).isEqualTo(7)

        val noProdSvc = SyncAdminController(emptyList(), publisher, stats)
        assertThat(noProdSvc.triggerProducts().data).isEqualTo(0)
    }

    @Test
    @DisplayName("capabilities 与 trigger：多店铺适配器按活跃授权店铺逐条展开")
    fun shouldExpandMultiShopCapabilitiesAndDelegateByShop() {
        val multiOrder = Mockito.mock(cc.miaooo.waves.ordersync.spi.MultiShopOrderPuller::class.java)
        Mockito.`when`(multiOrder.adapterName).thenReturn("MedusaOrderPuller")
        Mockito.`when`(multiOrder.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(multiOrder.activeShopCodes()).thenReturn(listOf("MEDUSA-A", "MEDUSA-B"))

        val multiProd = Mockito.mock(cc.miaooo.waves.ordersync.spi.MultiShopProductPuller::class.java)
        Mockito.`when`(multiProd.adapterName).thenReturn("MedusaProductPuller")
        Mockito.`when`(multiProd.platform).thenReturn(SalesPlatform.INDEPENDENT)
        Mockito.`when`(multiProd.activeShopCodes()).thenReturn(listOf("MEDUSA-A"))

        val orderDocSvc = Mockito.mock(OrderDocumentSyncService::class.java)
        val prodDocSvc = Mockito.mock(ProductSyncService::class.java)
        Mockito.`when`(orderDocSvc.syncOnceForShop(multiOrder, "MEDUSA-A")).thenReturn(2)
        Mockito.`when`(orderDocSvc.syncOnceForShop(multiOrder, "MEDUSA-B")).thenReturn(4)
        Mockito.`when`(prodDocSvc.syncOnceForShop(multiProd, "MEDUSA-A")).thenReturn(5)

        val controller = SyncAdminController(
            synchronizers = emptyList(),
            publisher = publisher,
            stats = stats,
            orderPullers = listOf(multiOrder),
            productPullers = listOf(multiProd),
            inventoryPushers = emptyList(),
            trackingPushers = emptyList(),
            orderCancelPushers = emptyList(),
            orderDocumentSyncService = orderDocSvc,
            productSyncService = prodDocSvc,
        )

        val caps = controller.capabilities().data!!
        assertThat(caps).hasSize(3)
        assertThat(caps.filter { it.capability == "PULL_ORDERS" }.map { it.shopCode })
            .containsExactly("MEDUSA-A", "MEDUSA-B")
        assertThat(controller.trigger(SalesPlatform.INDEPENDENT).data).isEqualTo(6)
        assertThat(controller.triggerProducts().data).isEqualTo(5)
    }

    @Test
    @DisplayName("trigger：与定时任务共用互斥锁但忽略定时冷却窗口")
    fun shouldShareMutexWithSchedulerAndIgnoreCadenceCooldown() {
        val lock = cc.miaooo.waves.common.lock.LocalDistributedLock()
        val orders = listOf(order("SO-1"))
        val amazon = StubSynchronizer(SalesPlatform.AMAZON, orders)
        Mockito.`when`(publisher.publishAll(orders)).thenReturn(1)

        val controller = SyncAdminController(
            synchronizers = listOf(amazon),
            publisher = publisher,
            stats = stats,
            orderPullers = emptyList(),
            productPullers = emptyList(),
            inventoryPushers = emptyList(),
            trackingPushers = emptyList(),
            orderCancelPushers = emptyList(),
            orderDocumentSyncService = null,
            productSyncService = null,
            distributedLock = lock,
        )

        val key = cc.miaooo.waves.ordersync.scheduler.SyncLockKeys.legacyOrderSync(SalesPlatform.AMAZON)
        // 模拟定时任务刚跑完并写入 60s 冷却
        lock.withScheduledLock(
            key = key,
            ttl = java.time.Duration.ofSeconds(30),
            cadenceCooldown = java.time.Duration.ofSeconds(60),
        ) { "sched-done" }

        // 手动触发应忽略冷却立即执行
        assertThat(controller.trigger(SalesPlatform.AMAZON).data).isEqualTo(1)

        // 若锁正在被持有，则跳过不重复拉取
        val handle = lock.tryLock(key, java.time.Duration.ofSeconds(30))
        assertThat(handle).isNotNull()
        assertThat(controller.trigger(SalesPlatform.AMAZON).data).isEqualTo(0)
        handle!!.unlock()

        // 释放后再次可执行
        assertThat(controller.trigger(SalesPlatform.AMAZON).data).isEqualTo(1)
    }
}
