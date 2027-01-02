package cc.miaooo.waves.ordersync.scheduler

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.scheduling.TaskScheduler
import org.springframework.scheduling.Trigger
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime

/**
 * #73 拉单调度单测：通过捕获型 TaskScheduler 拿到注册的 fixed-delay 任务后手动触发，
 * 验证「单轮失败隔离」与「统计状态更新」——pull 异常被吸收、空结果记录零值、
 * 部分投递失败计入 failed，不影响下一轮。
 */
@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class SyncSchedulingConfigTest {

    @Mock private lateinit var taskScheduler: TaskScheduler
    @Mock private lateinit var publisher: PlatformOrderPublisher

    private lateinit var stats: SyncStats

    /** 行为可控的同步器桩：pull 结果与是否抛异常均可按用例注入。 */
    private class StubSynchronizer(
        override val platform: SalesPlatform,
        override val intervalMs: Long,
        override val initialDelayMs: Long = 0L,
        var pulled: List<PlatformOrder> = emptyList(),
        var error: RuntimeException? = null,
    ) : OrderSynchronizer {
        var pullCount: Int = 0
            private set
        var committedCount: Int = 0
            private set

        override fun pull(): List<PlatformOrder> {
            pullCount++
            error?.let { throw it }
            return pulled
        }

        override fun onBatchPublished(orders: List<PlatformOrder>) {
            committedCount++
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

    private fun registeredTicks(vararg synchronizers: OrderSynchronizer): List<Runnable> {
        return registeredTasks(*synchronizers).map { it.first }
    }

    private fun registeredTasks(vararg synchronizers: OrderSynchronizer): List<Pair<Runnable, Trigger>> {
        val config = SyncSchedulingConfig(
            synchronizers = synchronizers.toList(),
            publisher = publisher,
            stats = stats,
            orderPullers = emptyList(),
            orderDocumentSyncService = null,
            productPullers = emptyList(),
            productSyncService = null,
            distributedLock = cc.miaooo.waves.common.lock.LocalDistributedLock(),
            lockCadenceRatio = 0.0,
        )
        val registrar = ScheduledTaskRegistrar().apply { setTaskScheduler(taskScheduler) }
        config.configureTasks(registrar)
        registrar.afterPropertiesSet()

        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        val triggerCaptor = ArgumentCaptor.forClass(Trigger::class.java)
        verify(taskScheduler, org.mockito.Mockito.times(synchronizers.size))
            .schedule(runnableCaptor.capture() ?: Runnable {}, triggerCaptor.capture() ?: Trigger { Instant.EPOCH })
        return runnableCaptor.allValues.zip(triggerCaptor.allValues)
    }

    @Test
    @DisplayName("configureTasks：无同步器 bean 时不注册任何调度任务（调度器空转）")
    fun shouldRegisterNothingWhenNoSynchronizer() {
        val config = SyncSchedulingConfig(emptyList(), publisher, stats)
        val registrar = ScheduledTaskRegistrar().apply { setTaskScheduler(taskScheduler) }

        config.configureTasks(registrar)
        registrar.afterPropertiesSet()

        verifyNoInteractions(taskScheduler)
    }

    @Test
    @DisplayName("configureTasks：每个同步器各注册一个动态 Trigger 任务，运行时改 intervalMs 下一轮生效")
    fun shouldRegisterOneDynamicTriggerTaskPerSynchronizer() {
        val dynamicSync = object : OrderSynchronizer {
            override val platform: SalesPlatform = SalesPlatform.AMAZON
            var currentInterval: Long = 5000L
            override val intervalMs: Long get() = currentInterval
            override val initialDelayMs: Long = 200L
            override fun pull(): List<PlatformOrder> = emptyList()
        }
        val secondSync = StubSynchronizer(SalesPlatform.SHOPIFY, intervalMs = 3000L)
        val tasks = registeredTasks(dynamicSync, secondSync)

        assertThat(tasks).hasSize(2)
        val trigger = tasks[0].second
        val base = Instant.parse("2026-01-01T00:00:00Z")
        val firstCtx = org.springframework.scheduling.support.SimpleTriggerContext(Clock.fixed(base, java.time.ZoneOffset.UTC))
        assertThat(trigger.nextExecution(firstCtx)).isEqualTo(base.plusMillis(200L))

        val afterFirst = org.springframework.scheduling.support.SimpleTriggerContext(base, base.plusMillis(200L), base.plusMillis(250L))
        assertThat(trigger.nextExecution(afterFirst)).isEqualTo(base.plusMillis(5250L))

        dynamicSync.currentInterval = 1200L
        assertThat(trigger.nextExecution(afterFirst)).isEqualTo(base.plusMillis(1450L))
    }

    @Test
    @DisplayName("runOneTick：拉取并投递后按平台更新统计快照（pulled/published/failed）")
    fun shouldRecordStatsAfterSuccessfulTick() {
        val sync = StubSynchronizer(SalesPlatform.AMAZON, intervalMs = 1000L, pulled = listOf(order("SO-1"), order("SO-2"), order("SO-3")))
        `when`(publisher.publishAll(sync.pulled)).thenReturn(2)

        registeredTicks(sync).single().run()

        val snap = stats.snapshot().getValue(SalesPlatform.AMAZON)
        assertThat(snap.pulled).isEqualTo(3)
        assertThat(snap.published).isEqualTo(2)
        // failed = pulled - published，部分投递失败不阻断批次，也不推进游标
        assertThat(snap.failed).isEqualTo(1)
        assertThat(sync.committedCount).isEqualTo(0)
    }

    @Test
    @DisplayName("runOneTick：全部投递成功时回调 onBatchPublished 推进游标")
    fun shouldCommitCursorWhenAllPublishedInTick() {
        val sync = StubSynchronizer(SalesPlatform.AMAZON, intervalMs = 1000L, pulled = listOf(order("SO-1"), order("SO-2")))
        `when`(publisher.publishAll(sync.pulled)).thenReturn(2)

        registeredTicks(sync).single().run()

        assertThat(sync.committedCount).isEqualTo(1)
    }

    @Test
    @DisplayName("runOneTick：pull 抛异常时被吸收，本轮记零值统计且不影响调度线程")
    fun shouldAbsorbPullFailureAndRecordZeroStats() {
        val sync = StubSynchronizer(
            SalesPlatform.AMAZON,
            intervalMs = 1000L,
            error = RuntimeException("platform api timeout"),
        )

        val tick = registeredTicks(sync).single()
        assertThatCode { tick.run() }.doesNotThrowAnyException()

        val snap = stats.snapshot().getValue(SalesPlatform.AMAZON)
        assertThat(snap.pulled).isEqualTo(0)
        assertThat(snap.published).isEqualTo(0)
        assertThat(snap.failed).isEqualTo(0)
        verifyNoInteractions(publisher)
    }

    @Test
    @DisplayName("runOneTick：本轮无新订单返回空列表，记零值统计且不触发投递")
    fun shouldRecordZeroStatsWhenNoNewOrders() {
        val sync = StubSynchronizer(SalesPlatform.SHOPIFY, intervalMs = 1000L, pulled = emptyList())

        registeredTicks(sync).single().run()

        val snap = stats.snapshot().getValue(SalesPlatform.SHOPIFY)
        assertThat(snap.pulled).isEqualTo(0)
        assertThat(snap.published).isEqualTo(0)
        verifyNoInteractions(publisher)
    }

    @Test
    @DisplayName("runOneTick：连续多轮 tick 统计为「最近一次快照」，后写覆盖前写")
    fun shouldOverwriteStatsAcrossTicks() {
        val sync = StubSynchronizer(SalesPlatform.AMAZON, intervalMs = 1000L, pulled = listOf(order("SO-1")))
        `when`(publisher.publishAll(sync.pulled)).thenReturn(1)
        val tick = registeredTicks(sync).single()

        tick.run()
        sync.pulled = listOf(order("SO-2"), order("SO-3"))
        `when`(publisher.publishAll(sync.pulled)).thenReturn(0)
        tick.run()

        val snap = stats.snapshot().getValue(SalesPlatform.AMAZON)
        assertThat(snap.pulled).isEqualTo(2)
        assertThat(snap.published).isEqualTo(0)
        assertThat(snap.failed).isEqualTo(2)
    }

    @Test
    @DisplayName("runOrderPullerTick / runProductPullerTick：动态响应授权开关启停多店铺拉取")
    fun shouldDynamicallyStartAndStopMultiShopPullers() {
        val activeShops = mutableListOf<String>()
        val orderPuller = object : cc.miaooo.waves.ordersync.spi.MultiShopOrderPuller {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean get() = activeShops.isNotEmpty()
            override val shopCode: String = "MEDUSA"
            override val adapterKey: String = "medusa:orders:MEDUSA"
            override val mapperVersion: Int = 1
            override fun activeShopCodes(): List<String> = activeShops.toList()
            override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean =
                this.platform == platform && shopCode in activeShops
            override fun adapterKeyFor(shopCode: String): String = "medusa:orders:$shopCode"
            override fun pullOrders(cursor: cc.miaooo.waves.ordersync.spi.SyncCursor?, limit: Int) =
                cc.miaooo.waves.ordersync.spi.OrderPullBatch(emptyList())
            override fun pullOrders(shopCode: String, cursor: cc.miaooo.waves.ordersync.spi.SyncCursor?, limit: Int) =
                cc.miaooo.waves.ordersync.spi.OrderPullBatch(emptyList())
            override fun mapDocument(shopCode: String, rawPayloadJson: String) =
                cc.miaooo.waves.ordersync.spi.OrderMapResult.Skipped("stub")
        }
        val productPuller = object : cc.miaooo.waves.ordersync.spi.MultiShopProductPuller {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean get() = activeShops.isNotEmpty()
            override val shopCode: String = "MEDUSA"
            override val adapterKey: String = "medusa:products:MEDUSA"
            override val mapperVersion: Int = 1
            override fun activeShopCodes(): List<String> = activeShops.toList()
            override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean =
                this.platform == platform && shopCode in activeShops
            override fun adapterKeyFor(shopCode: String): String = "medusa:products:$shopCode"
            override fun pullProducts(cursor: cc.miaooo.waves.ordersync.spi.SyncCursor?, limit: Int) =
                cc.miaooo.waves.ordersync.spi.ProductPullBatch(emptyList())
            override fun pullProducts(shopCode: String, cursor: cc.miaooo.waves.ordersync.spi.SyncCursor?, limit: Int) =
                cc.miaooo.waves.ordersync.spi.ProductPullBatch(emptyList())
            override fun pullProductsBySkus(shopCode: String, skus: Set<String>) = emptyList<cc.miaooo.waves.ordersync.spi.RawExternalProduct>()
            override fun mapDocument(shopCode: String, rawPayloadJson: String) = emptyList<cc.miaooo.waves.ordersync.spi.ExternalProduct>()
        }

        val orderDocSvc = org.mockito.Mockito.mock(cc.miaooo.waves.ordersync.document.OrderDocumentSyncService::class.java)
        val prodDocSvc = org.mockito.Mockito.mock(cc.miaooo.waves.ordersync.document.ProductSyncService::class.java)
        `when`(orderDocSvc.syncOnceForShop(orderPuller, "MEDUSA-1")).thenReturn(2)
        `when`(orderDocSvc.syncOnceForShop(orderPuller, "MEDUSA-2")).thenReturn(1)
        `when`(prodDocSvc.syncOnceForShop(productPuller, "MEDUSA-1")).thenReturn(5)

        val config = SyncSchedulingConfig(
            synchronizers = emptyList(),
            publisher = publisher,
            stats = stats,
            orderPullers = listOf(orderPuller),
            orderDocumentSyncService = orderDocSvc,
            productPullers = listOf(productPuller),
            productSyncService = prodDocSvc,
        )
        val registrar = ScheduledTaskRegistrar().apply { setTaskScheduler(taskScheduler) }
        config.configureTasks(registrar)
        registrar.afterPropertiesSet()

        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        val triggerCaptor = ArgumentCaptor.forClass(Trigger::class.java)
        verify(taskScheduler, org.mockito.Mockito.times(2))
            .schedule(runnableCaptor.capture() ?: Runnable {}, triggerCaptor.capture() ?: Trigger { Instant.EPOCH })
        val (orderTick, productTick) = runnableCaptor.allValues

        // 1. 授权关闭时静默跳过
        orderTick.run()
        productTick.run()
        verifyNoInteractions(orderDocSvc, prodDocSvc)

        // 2. 收到 Kafka 开启两家店铺授权后立即拉取两家
        activeShops.addAll(listOf("MEDUSA-1", "MEDUSA-2"))
        orderTick.run()
        productTick.run()
        verify(orderDocSvc).syncOnceForShop(orderPuller, "MEDUSA-1")
        verify(orderDocSvc).syncOnceForShop(orderPuller, "MEDUSA-2")
        verify(prodDocSvc).syncOnceForShop(productPuller, "MEDUSA-1")
        verify(prodDocSvc).syncOnceForShop(productPuller, "MEDUSA-2")
        assertThat(stats.snapshot().getValue(SalesPlatform.INDEPENDENT).published).isEqualTo(3)

        // 3. 关闭授权后立即停止调用
        activeShops.clear()
        org.mockito.Mockito.reset(orderDocSvc, prodDocSvc)
        orderTick.run()
        productTick.run()
        verifyNoInteractions(orderDocSvc, prodDocSvc)
    }

    @Test
    @DisplayName("分布式锁：双实例并发触发仅执行一次，冷却期内第二实例跳过且不污染 SyncStats")
    fun shouldDeduplicateAcrossInstancesWithSharedDistributedLock() {
        val sharedClock = object : Clock() {
            var now: Instant = Instant.parse("2027-01-01T00:00:00Z")
            override fun getZone() = java.time.ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant(): Instant = now
        }
        val sharedLock = cc.miaooo.waves.common.lock.LocalDistributedLock(clock = sharedClock)
        val sync1 = StubSynchronizer(SalesPlatform.AMAZON, intervalMs = 10_000L, pulled = listOf(order("SO-1")))
        val sync2 = StubSynchronizer(SalesPlatform.AMAZON, intervalMs = 10_000L, pulled = listOf(order("SO-2")))
        `when`(publisher.publishAll(org.mockito.ArgumentMatchers.anyList())).thenReturn(1)

        val stats1 = SyncStats()
        val stats2 = SyncStats()
        val cfg1 = SyncSchedulingConfig(
            synchronizers = listOf(sync1),
            publisher = publisher,
            stats = stats1,
            orderPullers = emptyList(),
            orderDocumentSyncService = null,
            productPullers = emptyList(),
            productSyncService = null,
            distributedLock = sharedLock,
            orderPullLockTtlMs = 30_000L,
            lockCadenceRatio = 0.8,
        )
        val cfg2 = SyncSchedulingConfig(
            synchronizers = listOf(sync2),
            publisher = publisher,
            stats = stats2,
            orderPullers = emptyList(),
            orderDocumentSyncService = null,
            productPullers = emptyList(),
            productSyncService = null,
            distributedLock = sharedLock,
            orderPullLockTtlMs = 30_000L,
            lockCadenceRatio = 0.8,
        )

        val scheduler1 = org.mockito.Mockito.mock(TaskScheduler::class.java)
        val scheduler2 = org.mockito.Mockito.mock(TaskScheduler::class.java)
        val cap1 = ArgumentCaptor.forClass(Runnable::class.java)
        val cap2 = ArgumentCaptor.forClass(Runnable::class.java)
        val trigCap = ArgumentCaptor.forClass(Trigger::class.java)

        val r1 = ScheduledTaskRegistrar().apply { setTaskScheduler(scheduler1) }
        cfg1.configureTasks(r1)
        r1.afterPropertiesSet()
        verify(scheduler1).schedule(cap1.capture() ?: Runnable {}, trigCap.capture() ?: Trigger { Instant.EPOCH })

        val r2 = ScheduledTaskRegistrar().apply { setTaskScheduler(scheduler2) }
        cfg2.configureTasks(r2)
        r2.afterPropertiesSet()
        verify(scheduler2).schedule(cap2.capture() ?: Runnable {}, trigCap.capture() ?: Trigger { Instant.EPOCH })

        cap1.value.run()
        cap2.value.run()

        assertThat(sync1.pullCount).isEqualTo(1)
        assertThat(sync2.pullCount).isEqualTo(0)
        assertThat(stats1.snapshot().getValue(SalesPlatform.AMAZON).published).isEqualTo(1)
        assertThat(stats2.snapshot()).doesNotContainKey(SalesPlatform.AMAZON)

        // 冷却窗口到期后允许下一轮执行
        sharedClock.now = sharedClock.now.plusSeconds(9)
        cap2.value.run()
        assertThat(sync2.pullCount).isEqualTo(1)
    }

    @Test
    @DisplayName("分布式锁：多店铺订单拉取器按店铺独立加锁，互不阻塞")
    fun shouldLockMultiShopOrderPullerPerShop() {
        val sharedLock = cc.miaooo.waves.common.lock.LocalDistributedLock()
        val multiOrder = object : cc.miaooo.waves.ordersync.spi.MultiShopOrderPuller {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override val shopCode: String = "MEDUSA"
            override val adapterKey: String = "medusa:orders:MEDUSA"
            override val mapperVersion: Int = 1
            override fun activeShopCodes(): List<String> = listOf("SHOP-A", "SHOP-B")
            override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean = true
            override fun adapterKeyFor(shopCode: String): String = "medusa:orders:$shopCode"
            override fun pullOrders(cursor: cc.miaooo.waves.ordersync.spi.SyncCursor?, limit: Int) =
                cc.miaooo.waves.ordersync.spi.OrderPullBatch(emptyList())
            override fun pullOrders(shopCode: String, cursor: cc.miaooo.waves.ordersync.spi.SyncCursor?, limit: Int) =
                cc.miaooo.waves.ordersync.spi.OrderPullBatch(emptyList())
            override fun mapDocument(shopCode: String, rawPayloadJson: String) =
                cc.miaooo.waves.ordersync.spi.OrderMapResult.Skipped("stub")
        }
        val orderDocSvc = org.mockito.Mockito.mock(cc.miaooo.waves.ordersync.document.OrderDocumentSyncService::class.java)
        `when`(orderDocSvc.syncOnceForShop(multiOrder, "SHOP-B")).thenReturn(4)

        // SHOP-A 被其他副本占用，SHOP-B 应正常执行
        val heldA = sharedLock.tryLock(SyncLockKeys.orderPull(multiOrder.adapterName, "SHOP-A"), java.time.Duration.ofSeconds(30))
        assertThat(heldA).isNotNull()

        val config = SyncSchedulingConfig(
            synchronizers = emptyList(),
            publisher = publisher,
            stats = stats,
            orderPullers = listOf(multiOrder),
            orderDocumentSyncService = orderDocSvc,
            productPullers = emptyList(),
            productSyncService = null,
            distributedLock = sharedLock,
        )
        val registrar = ScheduledTaskRegistrar().apply { setTaskScheduler(taskScheduler) }
        config.configureTasks(registrar)
        registrar.afterPropertiesSet()

        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        val triggerCaptor = ArgumentCaptor.forClass(Trigger::class.java)
        verify(taskScheduler).schedule(runnableCaptor.capture() ?: Runnable {}, triggerCaptor.capture() ?: Trigger { Instant.EPOCH })
        runnableCaptor.value.run()

        verify(orderDocSvc, org.mockito.Mockito.never()).syncOnceForShop(multiOrder, "SHOP-A")
        verify(orderDocSvc).syncOnceForShop(multiOrder, "SHOP-B")
        assertThat(stats.snapshot().getValue(SalesPlatform.INDEPENDENT).published).isEqualTo(4)
        heldA!!.unlock()
    }
}
