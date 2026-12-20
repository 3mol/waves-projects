package cc.miaooo.waves.stats.consumer

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.event.InventoryCostChangedPayload
import cc.miaooo.waves.common.event.PlatformOrderItemPayload
import cc.miaooo.waves.common.event.PlatformOrderPayload
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.stats.fact.StatsFactEvent
import cc.miaooo.waves.stats.projection.BatchApplyResult
import cc.miaooo.waves.stats.projection.StatsProjectionEngine
import cc.miaooo.waves.stats.translator.FulfillmentStatsTranslator
import cc.miaooo.waves.stats.translator.InventoryCostStatsTranslator
import cc.miaooo.waves.stats.translator.OrderStatsEventTranslator
import cc.miaooo.waves.stats.translator.SettlementStatsTranslator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.kafka.listener.CommonErrorHandler
import java.math.BigDecimal
import java.time.LocalDateTime

class StatsEventConsumerTest {

    private val projectionEngine = mock(StatsProjectionEngine::class.java)
    private val consumer = StatsEventConsumer(
        orderTranslator = OrderStatsEventTranslator(),
        inventoryCostTranslator = InventoryCostStatsTranslator(),
        settlementTranslator = SettlementStatsTranslator(),
        fulfillmentTranslator = FulfillmentStatsTranslator(),
        projectionEngine = projectionEngine,
    )

    @Test
    fun `listens to exact 9 topics and explicitly excludes PurchaseCostAdjusted`() {
        val topics = StatsEventConsumer::class.java.declaredMethods
            .mapNotNull { it.getAnnotation(KafkaListener::class.java) }
            .flatMap { it.topics.toList() }
            .toSet()

        val expected = setOf(
            "PlatformOrderReceived",
            "SalesOrderReceivableRequested",
            "InventoryCostChanged",
            "PurchaseInboundSettlementRequested",
            "PurchaseReturnSettlementRequested",
            "SettlementAdjustmentRequested",
            "ShipmentFreightSettlementRequested",
            "ShipmentCompleted",
            "TransferCompleted",
        )
        assertEquals(expected, topics)
        assertFalse(topics.contains("PurchaseCostAdjusted"))
    }

    @Test
    fun `forwards all 9 batch listener handlers to projectionEngine applyBatch`() {
        fun item(src: SettlementSourceType, code: String) = SettlementItemPayload(
            itemCode = code,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            sourceType = src,
            sourceCode = "SRC-1",
            amount = BigDecimal("10.00"),
            amountBase = BigDecimal("10.00"),
        )

        `when`(projectionEngine.applyBatch(org.mockito.ArgumentMatchers.anyList()))
            .thenReturn(BatchApplyResult(1, 1, 0))

        consumer.onPlatformOrders(
            listOf(
                PlatformOrderReceived(
                    "PO-1",
                    PlatformOrderPayload("SO-1", "PO-1", SalesPlatform.AMAZON, listOf(PlatformOrderItemPayload("PSKU-1", 1, BigDecimal.TEN)), LocalDateTime.now(), "AMZ-1"),
                ),
            ),
        )
        consumer.onSalesOrderReceivables(listOf(SalesOrderReceivableRequested("SO-1", item(SettlementSourceType.SALES_ORDER, "SI-1"))))
        consumer.onInventoryCostChanged(
            listOf(
                InventoryCostChanged(
                    "WH-1:SKU-1",
                    InventoryCostChangedPayload("WH-1", "SKU-1", "L1", 1L, CostLedgerEntryType.SALES_OUTBOUND, 9, BigDecimal("90"), BigDecimal("10"), 1L, 1L, -1, BigDecimal("-10")),
                ),
            ),
        )
        consumer.onPurchaseInboundSettlements(listOf(PurchaseInboundSettlementRequested("RO-1", item(SettlementSourceType.PURCHASE_INBOUND, "SI-2"))))
        consumer.onPurchaseReturnSettlements(listOf(PurchaseReturnSettlementRequested("PR-1", item(SettlementSourceType.PURCHASE_RETURN, "SI-3"))))
        consumer.onSettlementAdjustments(listOf(SettlementAdjustmentRequested("PA-1", item(SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT, "SI-4"))))
        consumer.onShipmentFreightSettlements(listOf(ShipmentFreightSettlementRequested("MPS-1", item(SettlementSourceType.SHIPMENT_FREIGHT, "SI-5"))))
        consumer.onShipmentsCompleted(listOf(ShipmentCompleted("MPS-1", ShipmentCompletedPayload("MPS-1", "WH-2", emptyList()))))
        consumer.onTransfersCompleted(listOf(TransferCompleted("TO-1", TransferCompletedPayload("TO-1", "WH-1", "WH-2", listOf(TransferItemSnapshot("SKU-1", 3))))))
        // 空批安全跳过
        consumer.onTransfersCompleted(emptyList())

        verify(projectionEngine, org.mockito.Mockito.times(9))
            .applyBatch(org.mockito.ArgumentMatchers.anyList())
    }

    @Test
    fun `persists valid prefix facts and throws BatchListenerFailedException with exact poison index`() {
        val valid = PlatformOrderReceived(
            "PO-1",
            PlatformOrderPayload("SO-1", "PO-1", SalesPlatform.AMAZON, listOf(PlatformOrderItemPayload("PSKU-1", 2, BigDecimal.TEN)), LocalDateTime.now(), "AMZ-1"),
        )
        val poison = PlatformOrderReceived(
            "PO-BAD",
            PlatformOrderPayload("SO-BAD", "PO-BAD", SalesPlatform.AMAZON, emptyList(), LocalDateTime.now(), "   "),
        )
        val trailing = PlatformOrderReceived(
            "PO-3",
            PlatformOrderPayload("SO-3", "PO-3", SalesPlatform.AMAZON, emptyList(), LocalDateTime.now(), "AMZ-1"),
        )

        val ex = assertThrows(BatchListenerFailedException::class.java) {
            consumer.onPlatformOrders(listOf(valid, poison, trailing))
        }
        assertEquals(1, ex.index)

        @Suppress("UNCHECKED_CAST")
        val captor = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<StatsFactEvent>>
        verify(projectionEngine).applyBatch(captor.capture() ?: emptyList())
        assertEquals(1, captor.value.size)
        assertEquals(valid.eventId, captor.value.single().eventId)
    }

    @Test
    fun `kafka config builds batch container factory with idleBetweenPolls and error handler`() {
        val config = StatsKafkaConfig()
        assertEquals("Asia/Shanghai", config.statsClock().zone.id)

        @Suppress("UNCHECKED_CAST")
        val consumerFactory = mock(ConsumerFactory::class.java) as ConsumerFactory<Any, Any>
        val errorHandler = mock(CommonErrorHandler::class.java)
        @Suppress("UNCHECKED_CAST")
        val provider = mock(ObjectProvider::class.java) as ObjectProvider<CommonErrorHandler>
        `when`(provider.ifAvailable).thenReturn(errorHandler)

        val factory = config.statsBatchKafkaListenerContainerFactory(consumerFactory, provider, 300L)
        assertTrue(factory.isBatchListener)
        assertEquals(300L, factory.containerProperties.idleBetweenPolls)
    }
}
