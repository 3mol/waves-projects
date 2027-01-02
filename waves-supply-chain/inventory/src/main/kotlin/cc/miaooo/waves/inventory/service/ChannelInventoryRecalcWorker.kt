package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import cc.miaooo.waves.common.event.SellableInventoryReportRequestedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.lock.DistributedLock
import cc.miaooo.waves.common.lock.LocalDistributedLock
import cc.miaooo.waves.common.lock.LockExecutionResult
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import cc.miaooo.waves.inventory.dto.ChannelReconcileRequest
import cc.miaooo.waves.inventory.dto.ChannelReconcileResponse
import cc.miaooo.waves.inventory.entity.LogicalInventory
import cc.miaooo.waves.inventory.entity.LogicalInventoryFlow
import cc.miaooo.waves.inventory.entity.RecalcQueueStatus
import cc.miaooo.waves.inventory.entity.SellableInventorySnapshot
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.entity.ShopSkuInventoryRule
import cc.miaooo.waves.inventory.repository.InventoryRepository
import cc.miaooo.waves.inventory.repository.LogicalInventoryFlowRepository
import cc.miaooo.waves.inventory.repository.LogicalInventoryRepository
import cc.miaooo.waves.inventory.repository.SellableInventorySnapshotRepository
import cc.miaooo.waves.inventory.repository.SellableRecalcQueueRepository
import cc.miaooo.waves.inventory.repository.ShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.ShopSkuInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.WarehouseRepository
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

@Service
class ChannelInventoryRecalcWorker(
    private val properties: ChannelInventoryProperties,
    private val queueRepository: SellableRecalcQueueRepository,
    private val inventoryRepository: InventoryRepository,
    private val warehouseRepository: WarehouseRepository,
    private val shopInventoryRuleRepository: ShopInventoryRuleRepository,
    private val shopSkuInventoryRuleRepository: ShopSkuInventoryRuleRepository,
    private val logicalInventoryRepository: LogicalInventoryRepository,
    private val logicalInventoryFlowRepository: LogicalInventoryFlowRepository,
    private val snapshotRepository: SellableInventorySnapshotRepository,
    private val goodsFeignClient: GoodsFeignClient,
    private val activeShopProvider: ActiveShopProvider = NoOpActiveShopProvider,
    private val warehouseScopeResolver: WarehouseScopeResolver = WarehouseScopeResolver(),
    private val centralInventoryService: CentralInventoryService = CentralInventoryService(
        inventoryRepository,
        warehouseRepository,
        warehouseScopeResolver,
    ),
    private val shopSkuInventoryRuleService: ShopSkuInventoryRuleService = ShopSkuInventoryRuleService(
        shopSkuInventoryRuleRepository,
        shopInventoryRuleRepository,
    ),
    private val logicalInventoryAllocator: LogicalInventoryAllocator = LogicalInventoryAllocator(),
    private val sellableQtyStrategy: SellableQtyStrategy = DirectSkuSellableQtyStrategy(),
    private val eventPublisher: EventPublisher? = null,
    private val transactionTemplate: TransactionTemplate? = null,
    private val meterRegistry: MeterRegistry? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val distributedLock: DistributedLock = LocalDistributedLock(),
) {

    @Autowired
    constructor(
        properties: ChannelInventoryProperties,
        queueRepository: SellableRecalcQueueRepository,
        inventoryRepository: InventoryRepository,
        warehouseRepository: WarehouseRepository,
        shopInventoryRuleRepository: ShopInventoryRuleRepository,
        shopSkuInventoryRuleRepository: ShopSkuInventoryRuleRepository,
        logicalInventoryRepository: LogicalInventoryRepository,
        logicalInventoryFlowRepository: LogicalInventoryFlowRepository,
        snapshotRepository: SellableInventorySnapshotRepository,
        goodsFeignClient: GoodsFeignClient,
        activeShopProvider: ActiveShopProvider,
        warehouseScopeResolver: WarehouseScopeResolver,
        centralInventoryService: CentralInventoryService,
        shopSkuInventoryRuleService: ShopSkuInventoryRuleService,
        logicalInventoryAllocator: LogicalInventoryAllocator,
        sellableQtyStrategy: SellableQtyStrategy,
        eventPublisher: EventPublisher?,
        transactionTemplate: TransactionTemplate?,
        meterRegistry: MeterRegistry?,
        distributedLock: DistributedLock,
    ) : this(
        properties = properties,
        queueRepository = queueRepository,
        inventoryRepository = inventoryRepository,
        warehouseRepository = warehouseRepository,
        shopInventoryRuleRepository = shopInventoryRuleRepository,
        shopSkuInventoryRuleRepository = shopSkuInventoryRuleRepository,
        logicalInventoryRepository = logicalInventoryRepository,
        logicalInventoryFlowRepository = logicalInventoryFlowRepository,
        snapshotRepository = snapshotRepository,
        goodsFeignClient = goodsFeignClient,
        activeShopProvider = activeShopProvider,
        warehouseScopeResolver = warehouseScopeResolver,
        centralInventoryService = centralInventoryService,
        shopSkuInventoryRuleService = shopSkuInventoryRuleService,
        logicalInventoryAllocator = logicalInventoryAllocator,
        sellableQtyStrategy = sellableQtyStrategy,
        eventPublisher = eventPublisher,
        transactionTemplate = transactionTemplate,
        meterRegistry = meterRegistry,
        clock = Clock.systemDefaultZone(),
        distributedLock = distributedLock,
    )

    private val log = LoggerFactory.getLogger(javaClass)

    init {
        if (meterRegistry != null) {
            Gauge.builder("waves_channel_recalc_queue_pending", queueRepository) { repo ->
                runCatching { repo.countPending().toDouble() }.getOrDefault(0.0)
            }
                .description("当前待重算渠道库存 SKU 队列深度")
                .register(meterRegistry)
        }
    }

    private data class SingleRecalcStats(
        val executed: Boolean,
        val dispatchedReports: Int,
        val skippedReports: Int,
    ) {
        companion object {
            val SKIPPED = SingleRecalcStats(executed = false, dispatchedReports = 0, skippedReports = 0)
        }
    }

    private data class PoolEntry(
        val scope: WarehouseScope,
        val participants: MutableList<LogicalAllocationParticipant> = mutableListOf(),
    )

    @Scheduled(fixedDelayString = "\${waves.inventory.channel.worker-poll-ms:500}")
    fun pollAndProcessDueEntries(): Int {
        if (!properties.workerEnabled) return 0
        val dueEntries = queueRepository.findDueEntries(LocalDateTime.now(clock), properties.workerBatchSize)
        var processed = 0
        for (entry in dueEntries) {
            try {
                val stats = recalculateInternal(
                    skuCode = entry.skuCode,
                    fallbackReason = entry.reason,
                    fallbackReferenceCode = entry.referenceCode,
                    fallbackForceReport = entry.forceReport,
                    fromQueue = true,
                )
                if (stats.executed) processed++
            } catch (ex: Exception) {
                log.warn("渠道库存队列重算失败 sku={}: {}", entry.skuCode, ex.message, ex)
            }
        }
        return processed
    }

    @Scheduled(fixedDelayString = "\${waves.inventory.channel.reconcile.interval-ms:1800000}")
    fun scheduledReconcile(): ChannelReconcileResponse? {
        if (!properties.reconcile.enabled) return null
        val ttl = Duration.ofMillis(properties.reconcile.lockTtlMs.coerceAtLeast(1000L))
        val maxHold = Duration.ofMillis(properties.reconcile.lockMaxHoldMs.coerceAtLeast(ttl.toMillis()))
        val cooldown = computeReconcileCooldown(properties.reconcile.intervalMs, properties.reconcile.cadenceRatio)
        return when (
            val result = distributedLock.withScheduledLock(
                key = FULL_RECONCILE_LOCK_KEY,
                ttl = ttl,
                cadenceCooldown = cooldown,
                maxHold = maxHold,
            ) {
                reconcileSkus(
                    skuCodes = collectAllKnownSkus(),
                    reason = ChannelRecalcTriggerReason.SCHEDULED_RECONCILE,
                    referenceCode = "SCHEDULED_RECONCILE",
                    forceReport = false,
                )
            }
        ) {
            is LockExecutionResult.Executed -> result.value
            is LockExecutionResult.Skipped -> {
                log.debug("跳过本轮定时渠道库存对账 reason={}", result.reason)
                null
            }
        }
    }

    fun reconcile(request: ChannelReconcileRequest): ChannelReconcileResponse {
        activeShopProvider.invalidate()
        val normSku = request.skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val normShop = request.shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

        if (normSku != null) {
            return reconcileSkus(
                skuCodes = listOf(normSku),
                reason = ChannelRecalcTriggerReason.MANUAL_RECONCILE,
                referenceCode = "MANUAL:$normSku",
                forceReport = request.forceReport,
            )
        }
        if (normShop != null) {
            val shopSkus = collectShopSkus(normShop)
            return reconcileSkus(
                skuCodes = shopSkus,
                reason = ChannelRecalcTriggerReason.MANUAL_RECONCILE,
                referenceCode = "MANUAL:$normShop",
                forceReport = request.forceReport,
            )
        }

        val ttl = Duration.ofMillis(properties.reconcile.lockTtlMs.coerceAtLeast(1000L))
        val maxHold = Duration.ofMillis(properties.reconcile.lockMaxHoldMs.coerceAtLeast(ttl.toMillis()))
        return when (
            val result = distributedLock.withLock(
                key = FULL_RECONCILE_LOCK_KEY,
                ttl = ttl,
                maxHold = maxHold,
            ) {
                reconcileSkus(
                    skuCodes = collectAllKnownSkus(),
                    reason = ChannelRecalcTriggerReason.MANUAL_RECONCILE,
                    referenceCode = "MANUAL:ALL",
                    forceReport = request.forceReport,
                )
            }
        ) {
            is LockExecutionResult.Executed -> result.value
            is LockExecutionResult.Skipped -> {
                log.warn("手动全量渠道库存对账被跳过 reason={}, detail={}", result.reason, result.message)
                throw BusinessException(
                    BusinessException.CHANNEL_RECONCILE_IN_PROGRESS,
                    "全量渠道库存对账正在进行中，请稍后再试",
                )
            }
        }
    }

    fun recalculateNow(
        skuCode: String,
        reason: ChannelRecalcTriggerReason = ChannelRecalcTriggerReason.MANUAL_RECONCILE,
        referenceCode: String? = null,
        forceReport: Boolean = false,
    ): ChannelReconcileResponse =
        reconcileSkus(listOf(skuCode), reason, referenceCode, forceReport)

    private fun reconcileSkus(
        skuCodes: Collection<String>,
        reason: ChannelRecalcTriggerReason,
        referenceCode: String?,
        forceReport: Boolean,
    ): ChannelReconcileResponse {
        val distinctSkus = skuCodes.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        var recalculated = 0
        var dispatched = 0
        var skipped = 0
        val failed = mutableListOf<String>()

        for (sku in distinctSkus) {
            try {
                val stats = recalculateInternal(
                    skuCode = sku,
                    fallbackReason = reason,
                    fallbackReferenceCode = referenceCode,
                    fallbackForceReport = forceReport,
                    fromQueue = false,
                )
                if (stats.executed) {
                    recalculated++
                    dispatched += stats.dispatchedReports
                    skipped += stats.skippedReports
                }
            } catch (ex: Exception) {
                log.warn("对账重算失败 sku={}: {}", sku, ex.message, ex)
                failed.add(sku)
            }
        }
        return ChannelReconcileResponse(
            triggeredSkus = distinctSkus.size,
            recalculatedSkus = recalculated,
            dispatchedReports = dispatched,
            skippedReports = skipped,
            failedSkus = failed,
        )
    }

    private fun recalculateInternal(
        skuCode: String,
        fallbackReason: ChannelRecalcTriggerReason,
        fallbackReferenceCode: String?,
        fallbackForceReport: Boolean,
        fromQueue: Boolean,
    ): SingleRecalcStats {
        val normSku = skuCode.trim()
        if (normSku.isEmpty()) return SingleRecalcStats.SKIPPED

        var snapshotVersion: Long? = null
        if (fromQueue) {
            val preCheck = queueRepository.findBySkuCode(normSku)
            if (preCheck == null || preCheck.status != RecalcQueueStatus.PENDING) {
                return SingleRecalcStats.SKIPPED
            }
            snapshotVersion = preCheck.version
        }

        val startNanos = System.nanoTime()
        var metricReason = fallbackReason
        try {
            // 在数据库事务外拉取 Feign 外部状态，绝不跨 HTTP 持有行锁
            val listings = goodsFeignClient.listGoodsBySkuCode(normSku).unwrapOrThrow()
            val activeShopCodes = activeShopProvider.getActiveShopCodes()

            val postCommitEvents = mutableListOf<SellableInventoryReportRequested>()
            val txResult = queueRepository.withSkuLock(normSku) {
                executeInTransaction {
                    val lockedEntry = if (fromQueue) {
                        queueRepository.lockForUpdateSkipLocked(normSku)
                            ?: return@executeInTransaction SingleRecalcStats.SKIPPED
                    } else {
                        null
                    }
                    val reason = lockedEntry?.reason ?: fallbackReason
                    metricReason = reason
                    val referenceCode = lockedEntry?.referenceCode ?: fallbackReferenceCode
                    val forceReport = lockedEntry?.forceReport ?: fallbackForceReport
                    val now = LocalDateTime.now(clock)

                    val (dispatched, skipped) = computeAndPersistInsideTx(
                        skuCode = normSku,
                        listings = listings,
                        activeShopCodes = activeShopCodes,
                        reason = reason,
                        referenceCode = referenceCode,
                        forceReport = forceReport,
                        now = now,
                        postCommitEvents = postCommitEvents,
                    )

                    if (lockedEntry != null) {
                        queueRepository.completeIfVersionMatches(normSku, snapshotVersion!!, now)
                    }
                    SingleRecalcStats(executed = true, dispatchedReports = dispatched, skippedReports = skipped)
                }
            }

            if (txResult.executed) {
                for (event in postCommitEvents) {
                    runCatching { eventPublisher?.publish(event) }
                        .onFailure {
                            log.warn(
                                "发布可售库存上报事件失败 sku={}, key={}: {}",
                                normSku,
                                event.aggregateId,
                                it.message,
                            )
                        }
                }
                recordMetrics(metricReason, "success", startNanos)
            }
            return txResult
        } catch (ex: Exception) {
            recordMetrics(metricReason, "failure", startNanos)
            throw ex
        }
    }

    private fun computeAndPersistInsideTx(
        skuCode: String,
        listings: List<GoodsClientResponse>,
        activeShopCodes: Set<String>?,
        reason: ChannelRecalcTriggerReason,
        referenceCode: String?,
        forceReport: Boolean,
        now: LocalDateTime,
        postCommitEvents: MutableList<SellableInventoryReportRequested>,
    ): Pair<Int, Int> {
        val allWarehouses = warehouseRepository.findAll()
        val skuInventories = inventoryRepository.listBySku(skuCode)
        val shopRulesByShop = shopInventoryRuleRepository.findAllOrdered().associateBy { it.shopCode }
        val skuRulesByShop = shopSkuInventoryRuleRepository.listBySkuCode(skuCode).associateBy { it.shopCode }

        val candidateShops = (shopRulesByShop.keys + skuRulesByShop.keys)
            .filter { activeShopCodes == null || it in activeShopCodes }
            .sorted()

        val poolsByKey = linkedMapOf<String, PoolEntry>()
        for (shopCode in candidateShops) {
            val shopRule = shopRulesByShop[shopCode]
            val skuRule = skuRulesByShop[shopCode]
            val effective = shopSkuInventoryRuleService.resolveEffectiveRule(shopCode, skuCode, shopRule, skuRule)
            if (effective.effectiveMode == LogicalStockMode.EXCLUSIVE ||
                effective.effectiveMode == LogicalStockMode.SHARED_POOL
            ) {
                val scope = warehouseScopeResolver.resolveScopeForRule(shopRule, allWarehouses)
                val pool = poolsByKey.getOrPut(scope.scopeKey) { PoolEntry(scope) }
                pool.participants.add(
                    LogicalAllocationParticipant(
                        shopCode = shopCode,
                        mode = effective.effectiveMode,
                        exclusiveQuota = effective.exclusiveQuota,
                        exclusivePriority = effective.exclusivePriority,
                        shareRatio = effective.effectiveShareRatio,
                    ),
                )
            }
        }

        val existingLogicalByShop = logicalInventoryRepository.listBySkuCode(skuCode).associateBy { it.shopCode }
        val allocatedByShop = linkedMapOf<String, Int>()

        for ((scopeKey, pool) in poolsByKey) {
            val centralQty = centralInventoryService.computeCentralQty(skuCode, pool.scope.warehouses, skuInventories)
            val result = logicalInventoryAllocator.allocate(scopeKey, centralQty, pool.participants)
            for ((shopCode, alloc) in result.allocations) {
                allocatedByShop[shopCode] = alloc.allocatedQty
                val existing = existingLogicalByShop[shopCode]
                val oldQty = existing?.allocatedQty ?: 0
                val logical = (existing ?: LogicalInventory().apply {
                    this.shopCode = shopCode
                    this.skuCode = skuCode
                }).apply {
                    this.scopeKey = scopeKey
                    this.logicalMode = alloc.mode
                    this.centralQty = centralQty
                    this.allocatedQty = alloc.allocatedQty
                    this.ratioNormalized = alloc.ratioNormalized
                    this.calcVersion += 1L
                }
                logicalInventoryRepository.save(logical)

                if (oldQty != alloc.allocatedQty) {
                    logicalInventoryFlowRepository.save(
                        LogicalInventoryFlow().apply {
                            this.shopCode = shopCode
                            this.skuCode = skuCode
                            this.scopeKey = scopeKey
                            this.logicalMode = alloc.mode
                            this.qtyBefore = oldQty
                            this.qtyAfter = alloc.allocatedQty
                            this.delta = alloc.allocatedQty - oldQty
                            this.centralQty = centralQty
                            this.triggerReason = reason
                            this.referenceCode = referenceCode
                        },
                    )
                }
            }
        }

        // 已停用或切回 DISABLED 的历史逻辑库存台账归零并记流水
        for ((shopCode, existing) in existingLogicalByShop) {
            if (shopCode !in allocatedByShop && existing.allocatedQty != 0) {
                val oldQty = existing.allocatedQty
                existing.logicalMode = LogicalStockMode.DISABLED
                existing.allocatedQty = 0
                existing.ratioNormalized = false
                existing.calcVersion += 1L
                logicalInventoryRepository.save(existing)

                logicalInventoryFlowRepository.save(
                    LogicalInventoryFlow().apply {
                        this.shopCode = shopCode
                        this.skuCode = skuCode
                        this.scopeKey = existing.scopeKey
                        this.logicalMode = LogicalStockMode.DISABLED
                        this.qtyBefore = oldQty
                        this.qtyAfter = 0
                        this.delta = -oldQty
                        this.centralQty = existing.centralQty
                        this.triggerReason = reason
                        this.referenceCode = referenceCode
                    },
                )
            }
        }

        var dispatched = 0
        var skipped = 0
        val seenOnSaleKeys = hashSetOf<Pair<String, String>>()

        val onSaleListings = listings
            .filter {
                val related = it.relatedSkuCode?.trim()
                it.salesStatus == SalesStatus.ON_SALE &&
                    it.shopCode.isNotBlank() &&
                    it.platformSku.isNotBlank() &&
                    (related.isNullOrEmpty() || related == skuCode)
            }
            .sortedWith(compareBy({ it.shopCode.trim().uppercase() }, { it.platformSku.trim() }))

        for (listing in onSaleListings) {
            val shopCode = listing.shopCode.trim().uppercase()
            val platformSku = listing.platformSku.trim()
            val salesPlatform = parsePlatform(listing.salesPlatform) ?: continue
            seenOnSaleKeys.add(shopCode to platformSku)

            val shopRule = shopRulesByShop[shopCode]
            val skuRule = skuRulesByShop[shopCode]
            val effective = shopSkuInventoryRuleService.resolveEffectiveRule(shopCode, skuCode, shopRule, skuRule)
            val scope = warehouseScopeResolver.resolveScopeForRule(shopRule, allWarehouses)
            val baseQty = if (effective.effectiveSellableSource == SellableStockSource.LOGICAL) {
                allocatedByShop[shopCode] ?: 0
            } else {
                centralInventoryService.computeCentralQty(skuCode, scope.warehouses, skuInventories)
            }
            val sellableQty = sellableQtyStrategy.calculate(baseQty, effective.effectiveSafetyStock)

            val snapshot = (snapshotRepository.findByShopCodeAndPlatformSku(shopCode, platformSku)
                ?: SellableInventorySnapshot().apply {
                    this.shopCode = shopCode
                    this.platformSku = platformSku
                }).apply {
                this.skuCode = skuCode
                this.salesPlatform = salesPlatform
                this.sellableSource = effective.effectiveSellableSource
                this.scopeKey = scope.scopeKey
                this.baseQty = baseQty
                this.safetyStock = effective.effectiveSafetyStock
                this.sellableQty = sellableQty
                this.lastCalculatedAt = now
            }

            val isShopActive = activeShopCodes == null || shopCode in activeShopCodes
            if (isShopActive && effective.effectiveReportEnabled) {
                if (snapshot.lastDispatchedQty != sellableQty || forceReport) {
                    dispatchSnapshotReport(
                        snapshot = snapshot,
                        sellableQty = sellableQty,
                        baseQty = baseQty,
                        safetyStock = effective.effectiveSafetyStock,
                        sellableSource = effective.effectiveSellableSource,
                        forceReport = forceReport,
                        reason = reason,
                        now = now,
                        postCommitEvents = postCommitEvents,
                    )
                    dispatched++
                } else {
                    snapshotRepository.save(snapshot)
                    meterRegistry?.counter("waves_channel_recalc_coalesced_total")?.increment()
                    skipped++
                }
            } else {
                snapshotRepository.save(snapshot)
            }
        }

        if (properties.zeroOnOffSale) {
            for (snap in snapshotRepository.listBySkuCode(skuCode)) {
                if ((snap.shopCode to snap.platformSku) !in seenOnSaleKeys) {
                    val shopRule = shopRulesByShop[snap.shopCode]
                    val skuRule = skuRulesByShop[snap.shopCode]
                    val effective = shopSkuInventoryRuleService.resolveEffectiveRule(snap.shopCode, skuCode, shopRule, skuRule)
                    snap.baseQty = 0
                    snap.sellableQty = 0
                    snap.lastCalculatedAt = now
                    val isShopActive = activeShopCodes == null || snap.shopCode in activeShopCodes
                    if (isShopActive && effective.effectiveReportEnabled &&
                        (snap.lastDispatchedQty != 0 || forceReport)
                    ) {
                        dispatchSnapshotReport(
                            snapshot = snap,
                            sellableQty = 0,
                            baseQty = 0,
                            safetyStock = effective.effectiveSafetyStock,
                            sellableSource = effective.effectiveSellableSource,
                            forceReport = forceReport,
                            reason = reason,
                            now = now,
                            postCommitEvents = postCommitEvents,
                        )
                        dispatched++
                    } else {
                        snapshotRepository.save(snap)
                    }
                }
            }
        }

        return dispatched to skipped
    }

    private fun dispatchSnapshotReport(
        snapshot: SellableInventorySnapshot,
        sellableQty: Int,
        baseQty: Int,
        safetyStock: Int,
        sellableSource: SellableStockSource,
        forceReport: Boolean,
        reason: ChannelRecalcTriggerReason,
        now: LocalDateTime,
        postCommitEvents: MutableList<SellableInventoryReportRequested>,
    ) {
        snapshot.reportVersion += 1L
        snapshot.lastDispatchedQty = sellableQty
        snapshot.lastDispatchedAt = now
        val saved = snapshotRepository.save(snapshot)

        val event = SellableInventoryReportRequested(
            aggregateId = "${saved.shopCode}:${saved.platformSku}",
            payload = SellableInventoryReportRequestedPayload(
                reportRequestId = UUID.randomUUID().toString(),
                shopCode = saved.shopCode,
                platformSku = saved.platformSku,
                skuCode = saved.skuCode,
                salesPlatform = saved.salesPlatform,
                sellableQty = sellableQty,
                reportVersion = saved.reportVersion,
                forceReport = forceReport,
                sellableSource = sellableSource,
                baseQty = baseQty,
                safetyStock = safetyStock,
                triggerReason = reason,
            ),
        )
        if (eventPublisher?.isTransactional == true) {
            eventPublisher.publish(event)
        } else {
            postCommitEvents.add(event)
        }
    }

    private fun collectAllKnownSkus(): Set<String> {
        val skus = linkedSetOf<String>()
        inventoryRepository.findAll().forEach { skus.add(it.skuCode) }
        logicalInventoryRepository.findAll().forEach { skus.add(it.skuCode) }
        shopSkuInventoryRuleRepository.findAll().forEach { skus.add(it.skuCode) }
        skus.addAll(snapshotRepository.findDistinctSkuCodes())
        return skus
    }

    private fun collectShopSkus(shopCode: String): Set<String> {
        val skus = linkedSetOf<String>()
        goodsFeignClient.listGoodsByShop(shopCode, null).unwrapOrThrow()
            .mapNotNullTo(skus) { it.relatedSkuCode?.trim()?.takeIf { s -> s.isNotEmpty() } }
        snapshotRepository.listByShopCode(shopCode).forEach { skus.add(it.skuCode) }
        logicalInventoryRepository.listByShopCode(shopCode).forEach { skus.add(it.skuCode) }
        shopSkuInventoryRuleRepository.listByShopCode(shopCode).forEach { skus.add(it.skuCode) }
        return skus
    }

    private fun <T> executeInTransaction(block: () -> T): T {
        val template = transactionTemplate ?: return block()
        return template.execute { block() }!!
    }

    private fun parsePlatform(raw: String): SalesPlatform? =
        runCatching { SalesPlatform.valueOf(raw.trim().uppercase()) }.getOrNull()

    private fun recordMetrics(reason: ChannelRecalcTriggerReason, outcome: String, startNanos: Long) {
        val registry = meterRegistry ?: return
        val tags = Tags.of("reason", reason.name, "outcome", outcome)
        registry.counter("waves_channel_recalc_total", tags).increment()
        registry.timer("waves_channel_recalc_duration").record(Duration.ofNanos(System.nanoTime() - startNanos))
    }

    private fun computeReconcileCooldown(intervalMs: Long, cadenceRatio: Double): Duration {
        if (cadenceRatio <= 0.0 || intervalMs < 1000L) return Duration.ZERO
        val rawMs = (intervalMs * cadenceRatio).toLong()
        val cappedMs = rawMs.coerceAtMost(intervalMs - 500L).coerceAtLeast(0L)
        return Duration.ofMillis(cappedMs)
    }

    companion object {
        const val FULL_RECONCILE_LOCK_KEY = "supply-chain:channel-inventory:reconcile:full"
    }
}
