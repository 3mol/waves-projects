package cc.miaooo.waves.stats.consumer

import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.projection.StatsProjectionEngine
import cc.miaooo.waves.stats.projection.StatsProjectionWriteLock
import cc.miaooo.waves.stats.translator.FulfillmentStatsTranslator
import cc.miaooo.waves.stats.translator.InventoryCostStatsTranslator
import cc.miaooo.waves.stats.translator.OrderStatsEventTranslator
import cc.miaooo.waves.stats.translator.SettlementStatsTranslator
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.stereotype.Component

/**
 * 统计中心 Kafka 微批消费者（共订阅 9 个业务主题）。
 *
 * 显式不订阅 `PurchaseCostAdjusted`（由 `waves-inventory` 落账后统一发出 `InventoryCostChanged`），
 * 避免采购价差调账造成 COGS 或成本调账双计。
 */
@Component
class StatsEventConsumer(
    private val orderTranslator: OrderStatsEventTranslator,
    private val inventoryCostTranslator: InventoryCostStatsTranslator,
    private val settlementTranslator: SettlementStatsTranslator,
    private val fulfillmentTranslator: FulfillmentStatsTranslator,
    private val projectionEngine: StatsProjectionEngine,
    private val projectionWriteLock: StatsProjectionWriteLock,
) {

    @KafkaListener(
        topics = [OrderStatsEventTranslator.TOPIC_PLATFORM_ORDER_RECEIVED],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onPlatformOrders(events: List<PlatformOrderReceived>) {
        processBatch(events, orderTranslator::translatePlatformOrder)
    }

    @KafkaListener(
        topics = [OrderStatsEventTranslator.TOPIC_SALES_ORDER_RECEIVABLE_REQUESTED],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onSalesOrderReceivables(events: List<SalesOrderReceivableRequested>) {
        processBatch(events, orderTranslator::translateSalesOrderReceivable)
    }

    @KafkaListener(
        topics = [InventoryCostStatsTranslator.TOPIC_INVENTORY_COST_CHANGED],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onInventoryCostChanged(events: List<InventoryCostChanged>) {
        processBatch(events, inventoryCostTranslator::translateInventoryCostChanged)
    }

    @KafkaListener(
        topics = [SettlementStatsTranslator.TOPIC_PURCHASE_INBOUND],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onPurchaseInboundSettlements(events: List<PurchaseInboundSettlementRequested>) {
        processBatch(events, settlementTranslator::translatePurchaseInbound)
    }

    @KafkaListener(
        topics = [SettlementStatsTranslator.TOPIC_PURCHASE_RETURN],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onPurchaseReturnSettlements(events: List<PurchaseReturnSettlementRequested>) {
        processBatch(events, settlementTranslator::translatePurchaseReturn)
    }

    @KafkaListener(
        topics = [SettlementStatsTranslator.TOPIC_SETTLEMENT_ADJUSTMENT],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onSettlementAdjustments(events: List<SettlementAdjustmentRequested>) {
        processBatch(events, settlementTranslator::translateSettlementAdjustment)
    }

    @KafkaListener(
        topics = [SettlementStatsTranslator.TOPIC_SHIPMENT_FREIGHT],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onShipmentFreightSettlements(events: List<ShipmentFreightSettlementRequested>) {
        processBatch(events, settlementTranslator::translateShipmentFreight)
    }

    @KafkaListener(
        topics = [FulfillmentStatsTranslator.TOPIC_SHIPMENT_COMPLETED],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onShipmentsCompleted(events: List<ShipmentCompleted>) {
        processBatch(events, fulfillmentTranslator::translateShipmentCompleted)
    }

    @KafkaListener(
        topics = [FulfillmentStatsTranslator.TOPIC_TRANSFER_COMPLETED],
        groupId = GROUP_ID,
        containerFactory = StatsKafkaConfig.BATCH_CONTAINER_FACTORY,
    )
    fun onTransfersCompleted(events: List<TransferCompleted>) {
        processBatch(events, fulfillmentTranslator::translateTransferCompleted)
    }

    private fun <E> processBatch(events: List<E>, translate: (E) -> StatsFactEvent) {
        if (events.isEmpty()) return
        val translated = ArrayList<StatsFactEvent>(events.size)
        for ((index, event) in events.withIndex()) {
            try {
                translated.add(translate(event))
            } catch (ex: Exception) {
                if (translated.isNotEmpty()) {
                    projectionWriteLock.withLock { projectionEngine.applyBatch(translated) }
                }
                throw BatchListenerFailedException("统计事件翻译失败(index=$index): ${ex.message}", ex, index)
            }
        }
        projectionWriteLock.withLock { projectionEngine.applyBatch(translated) }
    }

    companion object {
        const val GROUP_ID = "waves-stats"
    }
}
