package cc.miaooo.waves.ordersync.scheduler

import cc.miaooo.waves.common.lock.DistributedLock
import cc.miaooo.waves.common.lock.LocalDistributedLock
import cc.miaooo.waves.common.lock.LockExecutionResult
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.document.OrderDocumentSyncService
import cc.miaooo.waves.ordersync.document.ProductSyncService
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import cc.miaooo.waves.ordersync.spi.MultiShopOrderPuller
import cc.miaooo.waves.ordersync.spi.MultiShopProductPuller
import cc.miaooo.waves.ordersync.spi.PlatformOrderPuller
import cc.miaooo.waves.ordersync.spi.PlatformProductPuller
import cc.miaooo.waves.ordersync.spi.resolveActiveShopCodes
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.Trigger
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.SchedulingConfigurer
import org.springframework.scheduling.config.ScheduledTaskRegistrar
import java.time.Duration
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
    private val distributedLock: DistributedLock = LocalDistributedLock(),
    @Value("\${waves.sync.lock.order-pull-ttl-ms:60000}")
    private val orderPullLockTtlMs: Long = 60_000L,
    @Value("\${waves.sync.lock.product-pull-ttl-ms:120000}")
    private val productPullLockTtlMs: Long = 120_000L,
    @Value("\${waves.sync.lock.cadence-ratio:0.8}")
    private val lockCadenceRatio: Double = 0.8,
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
            orderPullers.forEach { puller ->
                log.info("register dynamic order puller: adapter={}, defaultShop={}", puller.adapterName, puller.shopCode)
                registrar.addTriggerTask(
                    { runOrderPullerTick(puller, orderDocumentSyncService) },
                    intervalTrigger({ orderPullInitialDelayMs }, { orderPullIntervalMs }),
                )
            }
        }

        if (productSyncService != null) {
            productPullers.forEach { puller ->
                log.info("register dynamic product puller: adapter={}, defaultShop={}", puller.adapterName, puller.shopCode)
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
        val lockKey = SyncLockKeys.legacyOrderSync(sync.platform)
        val ttl = Duration.ofMillis(orderPullLockTtlMs.coerceAtLeast(sync.intervalMs.coerceAtLeast(100L) * 2L))
        val cooldown = SyncLockKeys.computeCadenceCooldown(sync.intervalMs, lockCadenceRatio)

        val lockResult = distributedLock.withScheduledLock(
            key = lockKey,
            ttl = ttl,
            cadenceCooldown = cooldown,
        ) {
            val started = Instant.now()
            val pulled = runCatching { sync.pull() }
                .onFailure { log.warn("sync ${sync.platform} pull failed: ${it.message}") }
                .getOrDefault(emptyList())
            if (pulled.isEmpty()) {
                stats.record(sync.platform, pulled = 0, published = 0, failed = 0, elapsedMs = 0L)
                return@withScheduledLock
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
        if (lockResult is LockExecutionResult.Skipped) {
            log.debug("skip legacy sync tick platform={}, lockKey={}, reason={}", sync.platform, lockKey, lockResult.reason)
        }
    }

    private fun runOrderPullerTick(puller: PlatformOrderPuller, service: OrderDocumentSyncService) {
        val activeShops = puller.resolveActiveShopCodes()
        if (activeShops.isEmpty()) {
            return
        }
        val ttl = Duration.ofMillis(orderPullLockTtlMs.coerceAtLeast(1000L))
        val cooldown = SyncLockKeys.computeCadenceCooldown(orderPullIntervalMs, lockCadenceRatio)
        val started = Instant.now()
        var totalPublished = 0
        var executedShops = 0
        if (puller is MultiShopOrderPuller) {
            for (shop in activeShops) {
                val lockKey = SyncLockKeys.orderPull(puller.adapterName, shop)
                val lockResult = distributedLock.withScheduledLock(
                    key = lockKey,
                    ttl = ttl,
                    cadenceCooldown = cooldown,
                ) {
                    runCatching { service.syncOnceForShop(puller, shop) }
                        .onFailure { log.warn("order puller {} failed for shop={}: {}", puller.adapterName, shop, it.message) }
                        .getOrDefault(0)
                }
                when (lockResult) {
                    is LockExecutionResult.Executed -> {
                        executedShops++
                        totalPublished += lockResult.value
                    }
                    is LockExecutionResult.Skipped ->
                        log.debug("skip order puller tick adapter={}, shop={}, reason={}", puller.adapterName, shop, lockResult.reason)
                }
            }
        } else {
            val lockKey = SyncLockKeys.orderPull(puller.adapterName, puller.shopCode)
            val lockResult = distributedLock.withScheduledLock(
                key = lockKey,
                ttl = ttl,
                cadenceCooldown = cooldown,
            ) {
                runCatching { service.syncOnce(puller) }
                    .onFailure { log.warn("order puller {} failed: {}", puller.adapterName, it.message) }
                    .getOrDefault(0)
            }
            when (lockResult) {
                is LockExecutionResult.Executed -> {
                    executedShops++
                    totalPublished += lockResult.value
                }
                is LockExecutionResult.Skipped ->
                    log.debug("skip order puller tick adapter={}, shop={}, reason={}", puller.adapterName, puller.shopCode, lockResult.reason)
            }
        }
        if (executedShops == 0) {
            return
        }
        val elapsedMs = System.currentTimeMillis() - started.toEpochMilli()
        stats.record(puller.platform, pulled = totalPublished, published = totalPublished, failed = 0, elapsedMs = elapsedMs)
        log.info(
            "order puller tick: adapter={}, shops={}, executedShops={}, published={}, elapsedMs={}",
            puller.adapterName, activeShops, executedShops, totalPublished, elapsedMs,
        )
    }

    private fun runProductPullerTick(puller: PlatformProductPuller, service: ProductSyncService) {
        val activeShops = puller.resolveActiveShopCodes()
        if (activeShops.isEmpty()) {
            return
        }
        val ttl = Duration.ofMillis(productPullLockTtlMs.coerceAtLeast(1000L))
        val cooldown = SyncLockKeys.computeCadenceCooldown(productPullIntervalMs, lockCadenceRatio)
        val started = Instant.now()
        var totalPublished = 0
        var executedShops = 0
        if (puller is MultiShopProductPuller) {
            for (shop in activeShops) {
                val lockKey = SyncLockKeys.productPull(puller.adapterName, shop)
                val lockResult = distributedLock.withScheduledLock(
                    key = lockKey,
                    ttl = ttl,
                    cadenceCooldown = cooldown,
                ) {
                    runCatching { service.syncOnceForShop(puller, shop) }
                        .onFailure { log.warn("product puller {} failed for shop={}: {}", puller.adapterName, shop, it.message) }
                        .getOrDefault(0)
                }
                when (lockResult) {
                    is LockExecutionResult.Executed -> {
                        executedShops++
                        totalPublished += lockResult.value
                    }
                    is LockExecutionResult.Skipped ->
                        log.debug("skip product puller tick adapter={}, shop={}, reason={}", puller.adapterName, shop, lockResult.reason)
                }
            }
        } else {
            val lockKey = SyncLockKeys.productPull(puller.adapterName, puller.shopCode)
            val lockResult = distributedLock.withScheduledLock(
                key = lockKey,
                ttl = ttl,
                cadenceCooldown = cooldown,
            ) {
                runCatching { service.syncOnce(puller) }
                    .onFailure { log.warn("product puller {} failed: {}", puller.adapterName, it.message) }
                    .getOrDefault(0)
            }
            when (lockResult) {
                is LockExecutionResult.Executed -> {
                    executedShops++
                    totalPublished += lockResult.value
                }
                is LockExecutionResult.Skipped ->
                    log.debug("skip product puller tick adapter={}, shop={}, reason={}", puller.adapterName, puller.shopCode, lockResult.reason)
            }
        }
        if (executedShops == 0) {
            return
        }
        val elapsedMs = System.currentTimeMillis() - started.toEpochMilli()
        log.info(
            "product puller tick: adapter={}, shops={}, executedShops={}, publishedSkus={}, elapsedMs={}",
            puller.adapterName, activeShops, executedShops, totalPublished, elapsedMs,
        )
    }
}
