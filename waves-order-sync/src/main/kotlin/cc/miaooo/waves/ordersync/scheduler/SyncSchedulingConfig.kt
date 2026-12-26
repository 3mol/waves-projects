package cc.miaooo.waves.ordersync.scheduler

import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.Trigger
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.SchedulingConfigurer
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import java.time.Instant

/**
 * 同步器调度装配。
 *
 * 采用 [SchedulingConfigurer] 编程化注册：启动时把容器里所有 [OrderSynchronizer] bean
 * 各注册一个动态 [Trigger] 任务，每轮执行完成后实时读取 [OrderSynchronizer.intervalMs]，
 * 支持运行时调速即时生效。
 * 新增平台同步器无需改本类——丢一个 bean 进来就会被收集。
 *
 * 单轮失败隔离：`pull()` / `publishAll()` 抛出的异常被 catch 在 [runOneTick] 内，
 * 不向上传播，避免破坏调度线程。
 *
 * 默认串行（单线程 `TaskScheduler`）；某平台若需要并发拉取，再切 `ThreadPoolTaskScheduler`。
 */
@Configuration
@EnableScheduling
class SyncSchedulingConfig(
    private val synchronizers: List<OrderSynchronizer>,
    private val publisher: PlatformOrderPublisher,
    private val stats: SyncStats,
) : SchedulingConfigurer {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun configureTasks(registrar: ScheduledTaskRegistrar) {
        val activeSynchronizers = synchronizers.filter { sync ->
            if (!sync.enabled) {
                log.info("skip disabled OrderSynchronizer: platform={}", sync.platform)
                false
            } else {
                true
            }
        }
        if (activeSynchronizers.isEmpty()) {
            log.info("no active OrderSynchronizer bean registered — scheduler idle")
            return
        }
        activeSynchronizers.forEach { sync ->
            val interval = sync.intervalMs.coerceAtLeast(100L)
            val initialDelay = sync.initialDelayMs.coerceAtLeast(0L)
            log.info(
                "register sync task: platform={}, intervalMs={}, initialDelayMs={}",
                sync.platform, interval, initialDelay,
            )
            val trigger = Trigger { context ->
                val clockInstant = context.clock.instant()
                val lastCompletion = context.lastCompletion()
                if (lastCompletion == null) {
                    val delay = sync.initialDelayMs.coerceAtLeast(0L)
                    clockInstant.plusMillis(delay)
                } else {
                    val nextDelay = sync.intervalMs.coerceAtLeast(100L)
                    lastCompletion.plusMillis(nextDelay)
                }
            }
            registrar.addTriggerTask(
                { runOneTick(sync) },
                trigger,
            )
        }
    }

    /** 单轮调度：拉取 → 投递 → 记统计。任何异常都在这里被吸收。 */
    private fun runOneTick(sync: OrderSynchronizer) {
        val started = Instant.now()
        val pulled = runCatching { sync.pull() }
            .onFailure { log.warn("sync ${sync.platform} pull failed: ${it.message}") }
            .getOrDefault(emptyList())
        if (pulled.isEmpty()) {
            stats.record(sync.platform, pulled = 0, published = 0, failed = 0, elapsedMs = 0L)
            return
        }
        val published = publisher.publishAll(pulled)
        if (published == pulled.size) {
            runCatching { sync.onBatchPublished(pulled) }
                .onFailure { log.warn("sync ${sync.platform} cursor commit failed: ${it.message}") }
        }
        val failed = pulled.size - published
        val elapsedMs = System.currentTimeMillis() - started.toEpochMilli()
        stats.record(sync.platform, pulled = pulled.size, published = published, failed = failed, elapsedMs = elapsedMs)
        log.info(
            "sync tick: platform={}, pulled={}, published={}, failed={}, elapsedMs={}",
            sync.platform, pulled.size, published, failed, elapsedMs,
        )
    }
}
