package cc.miaooo.waves.ordersync.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.lock.DistributedLock
import cc.miaooo.waves.common.lock.LocalDistributedLock
import cc.miaooo.waves.common.lock.LockExecutionResult
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.document.OrderDocumentSyncService
import cc.miaooo.waves.ordersync.document.ProductSyncService
import cc.miaooo.waves.ordersync.document.dto.AdapterCapabilityResponse
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import cc.miaooo.waves.ordersync.scheduler.SyncLockKeys
import cc.miaooo.waves.ordersync.scheduler.SyncStats
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.security.RequirePermission
import cc.miaooo.waves.ordersync.spi.MultiShopOrderPuller
import cc.miaooo.waves.ordersync.spi.MultiShopProductPuller
import cc.miaooo.waves.ordersync.spi.PlatformAdapterPort
import cc.miaooo.waves.ordersync.spi.PlatformCapability
import cc.miaooo.waves.ordersync.spi.PlatformInventoryPusher
import cc.miaooo.waves.ordersync.spi.PlatformOrderCancelPusher
import cc.miaooo.waves.ordersync.spi.PlatformOrderPuller
import cc.miaooo.waves.ordersync.spi.PlatformProductPuller
import cc.miaooo.waves.ordersync.spi.PlatformProductPusher
import cc.miaooo.waves.ordersync.spi.PlatformTrackingPusher
import cc.miaooo.waves.ordersync.spi.resolveActiveShopCodes
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

@RestController
@RequestMapping("/api/sync")
class SyncAdminController @Autowired constructor(
    private val synchronizers: List<OrderSynchronizer>,
    private val publisher: PlatformOrderPublisher,
    private val stats: SyncStats,
    private val orderPullers: List<PlatformOrderPuller>,
    private val productPullers: List<PlatformProductPuller>,
    private val inventoryPushers: List<PlatformInventoryPusher>,
    private val trackingPushers: List<PlatformTrackingPusher>,
    private val orderCancelPushers: List<PlatformOrderCancelPusher>,
    private val orderDocumentSyncService: OrderDocumentSyncService?,
    private val productSyncService: ProductSyncService?,
    private val productPushers: List<PlatformProductPusher> = emptyList(),
    private val distributedLock: DistributedLock = LocalDistributedLock(),
    @Value("\${waves.sync.lock.order-pull-ttl-ms:60000}")
    private val orderPullLockTtlMs: Long = 60_000L,
    @Value("\${waves.sync.lock.product-pull-ttl-ms:120000}")
    private val productPullLockTtlMs: Long = 120_000L,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    constructor(
        synchronizers: List<OrderSynchronizer>,
        publisher: PlatformOrderPublisher,
        stats: SyncStats,
    ) : this(synchronizers, publisher, stats, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null, null, emptyList())

    @RequirePermission(OrderSyncPermission.SYNC_READ)
    @GetMapping("/status")
    fun status(): ResponseDto<Map<SalesPlatform, SyncStats.Snapshot>> =
        ResponseDto.success(stats.snapshot())

    @RequirePermission(OrderSyncPermission.SYNC_READ)
    @GetMapping("/capabilities")
    fun capabilities(): ResponseDto<List<AdapterCapabilityResponse>> {
        val list = mutableListOf<AdapterCapabilityResponse>()
        fun appendPort(port: PlatformAdapterPort, capability: PlatformCapability) {
            val activeShops = port.resolveActiveShopCodes()
            if (activeShops.isNotEmpty()) {
                activeShops.forEach { shop ->
                    list.add(AdapterCapabilityResponse(port.adapterName, capability.name, port.platform, shop, true))
                }
            } else {
                list.add(AdapterCapabilityResponse(port.adapterName, capability.name, port.platform, port.shopCode, false))
            }
        }
        productPullers.forEach { appendPort(it, PlatformCapability.PULL_PRODUCTS) }
        orderPullers.forEach { appendPort(it, PlatformCapability.PULL_ORDERS) }
        synchronizers.forEach {
            list.add(AdapterCapabilityResponse(it.javaClass.simpleName, PlatformCapability.PULL_ORDERS.name, it.platform, null, it.enabled))
        }
        inventoryPushers.forEach { appendPort(it, PlatformCapability.PUSH_SELLABLE_STOCK) }
        trackingPushers.forEach { appendPort(it, PlatformCapability.PUSH_TRACKING) }
        orderCancelPushers.forEach { appendPort(it, PlatformCapability.PUSH_ORDER_CANCEL) }
        productPushers.forEach { appendPort(it, PlatformCapability.PUSH_PRODUCTS) }
        return ResponseDto.success(list)
    }

    @RequirePermission(OrderSyncPermission.SYNC_TRIGGER)
    @PostMapping("/trigger/{platform}")
    fun trigger(@PathVariable platform: SalesPlatform): ResponseDto<Int> {
        var totalPublished = 0
        val orderTtl = Duration.ofMillis(orderPullLockTtlMs.coerceAtLeast(1000L))
        val matchingLegacy = synchronizers.filter { it.platform == platform }
        for (sync in matchingLegacy) {
            val lockKey = SyncLockKeys.legacyOrderSync(sync.platform)
            val lockResult = distributedLock.withLock(lockKey, orderTtl) {
                val pulled = sync.pull()
                val published = publisher.publishAll(pulled)
                if (pulled.isNotEmpty() && published == pulled.size) {
                    sync.onBatchPublished(pulled)
                }
                published
            }
            when (lockResult) {
                is LockExecutionResult.Executed -> totalPublished += lockResult.value
                is LockExecutionResult.Skipped ->
                    log.info("manual trigger skipped legacy sync platform={}, lockKey={}, reason={}", platform, lockKey, lockResult.reason)
            }
        }
        if (orderDocumentSyncService != null) {
            orderPullers.filter { it.platform == platform }.forEach { puller ->
                if (puller is MultiShopOrderPuller) {
                    puller.activeShopCodes().forEach { shop ->
                        val lockKey = SyncLockKeys.orderPull(puller.adapterName, shop)
                        val lockResult = distributedLock.withLock(lockKey, orderTtl) {
                            orderDocumentSyncService.syncOnceForShop(puller, shop)
                        }
                        when (lockResult) {
                            is LockExecutionResult.Executed -> totalPublished += lockResult.value
                            is LockExecutionResult.Skipped ->
                                log.info("manual trigger skipped order puller adapter={}, shop={}, reason={}", puller.adapterName, shop, lockResult.reason)
                        }
                    }
                } else if (puller.enabled) {
                    val lockKey = SyncLockKeys.orderPull(puller.adapterName, puller.shopCode)
                    val lockResult = distributedLock.withLock(lockKey, orderTtl) {
                        orderDocumentSyncService.syncOnce(puller)
                    }
                    when (lockResult) {
                        is LockExecutionResult.Executed -> totalPublished += lockResult.value
                        is LockExecutionResult.Skipped ->
                            log.info("manual trigger skipped order puller adapter={}, shop={}, reason={}", puller.adapterName, puller.shopCode, lockResult.reason)
                    }
                }
            }
        }
        return ResponseDto.success(totalPublished)
    }

    @RequirePermission(OrderSyncPermission.SYNC_TRIGGER)
    @PostMapping("/products/trigger")
    fun triggerProducts(): ResponseDto<Int> {
        val svc = productSyncService ?: return ResponseDto.success(0)
        var totalPublished = 0
        val productTtl = Duration.ofMillis(productPullLockTtlMs.coerceAtLeast(1000L))
        productPullers.forEach { puller ->
            if (puller is MultiShopProductPuller) {
                puller.activeShopCodes().forEach { shop ->
                    val lockKey = SyncLockKeys.productPull(puller.adapterName, shop)
                    val lockResult = distributedLock.withLock(lockKey, productTtl) {
                        svc.syncOnceForShop(puller, shop)
                    }
                    when (lockResult) {
                        is LockExecutionResult.Executed -> totalPublished += lockResult.value
                        is LockExecutionResult.Skipped ->
                            log.info("manual product trigger skipped adapter={}, shop={}, reason={}", puller.adapterName, shop, lockResult.reason)
                    }
                }
            } else if (puller.enabled) {
                val lockKey = SyncLockKeys.productPull(puller.adapterName, puller.shopCode)
                val lockResult = distributedLock.withLock(lockKey, productTtl) {
                    svc.syncOnce(puller)
                }
                when (lockResult) {
                    is LockExecutionResult.Executed -> totalPublished += lockResult.value
                    is LockExecutionResult.Skipped ->
                        log.info("manual product trigger skipped adapter={}, shop={}, reason={}", puller.adapterName, puller.shopCode, lockResult.reason)
                }
            }
        }
        return ResponseDto.success(totalPublished)
    }
}
