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
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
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

        override fun pull(): List<PlatformOrder> {
            pullCount++
            error?.let { throw it }
            return pulled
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
        val config = SyncSchedulingConfig(synchronizers.toList(), publisher, stats)
        // mock 会把 default 方法 getClock() 也拦截成 null，注册路径需要真实时钟
        `when`(taskScheduler.clock).thenReturn(Clock.systemUTC())
        val registrar = ScheduledTaskRegistrar().apply { setTaskScheduler(taskScheduler) }
        config.configureTasks(registrar)
        registrar.afterPropertiesSet()

        val captor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(taskScheduler, org.mockito.Mockito.times(synchronizers.size))
            .scheduleWithFixedDelay(captor.capture() ?: Runnable {}, anyInstant(), anyDuration())
        // 捕获顺序与传入顺序一致（verify 按调用序记录）
        return captor.allValues
    }

    private fun anyDuration(): Duration =
        org.mockito.ArgumentMatchers.any(Duration::class.java) ?: Duration.ofMillis(1)

    private fun anyInstant(): java.time.Instant =
        org.mockito.ArgumentMatchers.any(Instant::class.java) ?: Instant.EPOCH

    /** 混用 matcher 时原始值必须包 eq()，否则 matcher 数量不匹配 */
    private fun eqDuration(millis: Long): Duration =
        org.mockito.ArgumentMatchers.eq(Duration.ofMillis(millis)) ?: Duration.ofMillis(millis)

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
    @DisplayName("configureTasks：每个同步器各注册一个 fixed-delay 任务，间隔取同步器自报值")
    fun shouldRegisterOneFixedDelayTaskPerSynchronizer() {
        val ticks = registeredTicks(
            StubSynchronizer(SalesPlatform.AMAZON, intervalMs = 5000L),
            StubSynchronizer(SalesPlatform.SHOPIFY, intervalMs = 3000L),
        )

        assertThat(ticks).hasSize(2)
        verify(taskScheduler).scheduleWithFixedDelay(anyRunnable(), anyInstant(), eqDuration(5000L))
        verify(taskScheduler).scheduleWithFixedDelay(anyRunnable(), anyInstant(), eqDuration(3000L))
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
        // failed = pulled - published，部分投递失败不阻断批次
        assertThat(snap.failed).isEqualTo(1)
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

    private fun anyRunnable(): Runnable =
        org.mockito.ArgumentMatchers.any(Runnable::class.java) ?: Runnable {}
}
