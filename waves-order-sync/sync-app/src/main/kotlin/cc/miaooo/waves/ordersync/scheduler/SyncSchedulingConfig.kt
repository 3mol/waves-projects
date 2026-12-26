package cc.miaooo.waves.ordersync.scheduler

import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.document.OrderDocumentSyncService
import cc.miaooo.waves.ordersync.document.ProductSyncService
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import cc.miaooo.waves.ordersync.spi.PlatformOrderPuller
import cc.miaooo.waves.ordersync.spi.PlatformProductPuller
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.Trigger
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.SchedulingConfigurer
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import java.time.Instant

@Configuration
@EnableScheduling
class SyncSchedulingConfig @Autowired constructor(
    private val synchronizers: List<OrderSynchronizer>,
    private val publisher: PlatformOrderPublisher,
    private val stats: SyncStats,
    private val orderPullers: List<PlatformOrderPuller>,
    private val orderDocumentSyncService: OrderDocumentSyncService?,
    private val productPullers: List<PlatformProductPuller>,
    private val productSyncService: ProductSyncService?,
    @Value("\${waves.sync.medusa.interval-ms:15000}")
    private val orderPullIntervalMs: Long = 15_000L,
    @Value("\${waves.sync.medusa.product-interval-ms:60000}")
    private val productPullIntervalMs: Long = 60_000L,
    @Value("\${waves.sync.medusa.initial-delay-ms:5000}")
    private val orderPullInitialDelayMs: Long = 5_000L,
    @Value("\${waves.sync.medusa.product-initial-delay-ms:10000}")
    private val productPullInitialDelayMs: Long = 10_000L,
) : SchedulingConfigurer {

    constructor(
        synchronizers: List<OrderSynchronizer>,
        publisher: PlatformOrderPublisher,
        stats: SyncStats,
    ) : this(synchronizers, publisher, stats, emptyList(), null, emptyList(), null)

    private val log = LoggerFactory.getLogger(javaClass)

    override fun configureTasks(registrar: ScheduledTaskRegistrar) {
        synchronizers.filter { it.enabled }.forEach { sync ->
            log.info(
                "register legacy sync task: platform={}, intervalMs={}, initialDelayMs={}",
                sync.platform, sync.intervalMs.coerceAtLeast(100L), sync.initialDelayMs.coerceAtLeast(0L),
            )
            registrar.addTriggerTask(
                { runOneTick(sync) },
                intervalTrigger({ sync.initialDelayMs }, { sync.intervalMs }),
            )
        }

        if (orderDocumentSyncService != null) {
            orderPullers.filter { it.enabled }.forEach { puller ->
                log.info("register order puller: adapter={}, shop={}", puller.adapterName, puller.shopCode)
                registrar.addTriggerTask(
                    { runOrderPullerTick(puller, orderDocumentSyncService) },
                    intervalTrigger({ orderPullInitialDelayMs }, { orderPullIntervalMs }),
                )
            }
        }

        if (productSyncService != null) {
            productPullers.filter { it.enabled }.forEach { puller ->
                log.info("register product puller: adapter={}, shop={}", puller.adapterName, puller.shopCode)
                registrar.addTriggerTask(
                    { runProductPullerTick(puller, productSyncService) },
                    intervalTrigger({ productPullInitialDelayMs }, { productPullIntervalMs }),
                )
            }
        }
    }

    private fun intervalTrigger(initialDelay: () -> Long, interval: () -> Long) = Trigger { context ->
        val clockInstant = context.clock.instant()
        val lastCompletion = context.lastCompletion()
        if (lastCompletion == null) {
            clockInstant.plusMillis(initialDelay().coerceAtLeast(0L))
        } else {
            lastCompletion.plusMillis(interval().coerceAtLeast(100L))
        }
    }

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

    private fun runOrderPullerTick(puller: PlatformOrderPuller, service: OrderDocumentSyncService) {
        val started = Instant.now()
        val published = runCatching { service.syncOnce(puller) }
            .onFailure { log.warn("order puller {} failed: {}", puller.adapterName, it.message) }
            .getOrDefault(0)
        val elapsedMs = System.currentTimeMillis() - started.toEpochMilli()
        stats.record(puller.platform, pulled = published, published = published, failed = 0, elapsedMs = elapsedMs)
        log.info("order puller tick: adapter={}, published={}, elapsedMs={}", puller.adapterName, published, elapsedMs)
    }

    private fun runProductPullerTick(puller: PlatformProductPuller, service: ProductSyncService) {
        val started = Instant.now()
        val published = runCatching { service.syncOnce(puller) }
            .onFailure { log.warn("product puller {} failed: {}", puller.adapterName, it.message) }
            .getOrDefault(0)
        val elapsedMs = System.currentTimeMillis() - started.toEpochMilli()
        log.info("product puller tick: adapter={}, publishedSkus={}, elapsedMs={}", puller.adapterName, published, elapsedMs)
    }
}
