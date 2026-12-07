package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import cc.miaooo.waves.inventory.repository.InventoryRepository
import cc.miaooo.waves.inventory.repository.LogicalInventoryRepository
import cc.miaooo.waves.inventory.repository.SellableInventorySnapshotRepository
import cc.miaooo.waves.inventory.repository.SellableRecalcQueueRepository
import cc.miaooo.waves.inventory.repository.ShopSkuInventoryRuleRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime

@Component
class ChannelRecalcTrigger(
    private val queueRepository: SellableRecalcQueueRepository,
    private val inventoryRepository: InventoryRepository,
    private val logicalInventoryRepository: LogicalInventoryRepository,
    private val skuRuleRepository: ShopSkuInventoryRuleRepository,
    private val snapshotRepository: SellableInventorySnapshotRepository,
    private val properties: ChannelInventoryProperties,
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @Autowired
    constructor(
        queueRepository: SellableRecalcQueueRepository,
        inventoryRepository: InventoryRepository,
        logicalInventoryRepository: LogicalInventoryRepository,
        skuRuleRepository: ShopSkuInventoryRuleRepository,
        snapshotRepository: SellableInventorySnapshotRepository,
        properties: ChannelInventoryProperties,
    ) : this(
        queueRepository = queueRepository,
        inventoryRepository = inventoryRepository,
        logicalInventoryRepository = logicalInventoryRepository,
        skuRuleRepository = skuRuleRepository,
        snapshotRepository = snapshotRepository,
        properties = properties,
        clock = Clock.systemDefaultZone(),
    )

    fun enqueueSku(
        skuCode: String,
        reason: ChannelRecalcTriggerReason,
        referenceCode: String? = null,
        forceReport: Boolean = false,
        immediate: Boolean = false,
    ) {
        val normSku = skuCode.trim()
        if (normSku.isEmpty()) return
        val debounceMs = if (immediate) 0L else properties.debounceMs
        queueRepository.enqueue(
            skuCode = normSku,
            reason = reason,
            referenceCode = referenceCode,
            forceReport = forceReport,
            debounceMs = debounceMs,
            maxWaitMs = properties.maxWaitMs,
            now = LocalDateTime.now(clock),
        )
    }

    fun enqueueSkus(
        skuCodes: Collection<String>,
        reason: ChannelRecalcTriggerReason,
        referenceCode: String? = null,
        forceReport: Boolean = false,
        immediate: Boolean = false,
    ) {
        skuCodes
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .forEach { sku -> enqueueSku(sku, reason, referenceCode, forceReport, immediate) }
    }

    fun enqueueAllKnownSkus(
        reason: ChannelRecalcTriggerReason,
        referenceCode: String? = null,
    ) {
        val allSkus = linkedSetOf<String>()
        inventoryRepository.findAll().forEach { allSkus.add(it.skuCode) }
        logicalInventoryRepository.findAll().forEach { allSkus.add(it.skuCode) }
        skuRuleRepository.findAll().forEach { allSkus.add(it.skuCode) }
        allSkus.addAll(snapshotRepository.findDistinctSkuCodes())
        enqueueSkus(allSkus, reason, referenceCode)
    }

    fun enqueueWarehouseSkus(
        warehouseCode: String,
        reason: ChannelRecalcTriggerReason,
        referenceCode: String? = null,
    ) {
        val skus = inventoryRepository.listByWarehouse(warehouseCode)
            .map { it.skuCode }
            .toMutableSet()
        skus.addAll(snapshotRepository.findDistinctSkuCodes())
        enqueueSkus(skus, reason, referenceCode)
    }
}
