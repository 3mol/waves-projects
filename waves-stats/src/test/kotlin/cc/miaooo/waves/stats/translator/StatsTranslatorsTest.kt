package cc.miaooo.waves.stats.translator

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
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.fact.CostMovementCategory
import cc.miaooo.waves.stats.fact.FulfillmentMilestoneType
import cc.miaooo.waves.stats.fact.ProcurementFactType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

class StatsTranslatorsTest {

    private val orderTranslator = OrderStatsEventTranslator()
    private val costTranslator = InventoryCostStatsTranslator()
    private val settlementTranslator = SettlementStatsTranslator()
    private val fulfillmentTranslator = FulfillmentStatsTranslator()

    @Test
    fun `order translator maps PlatformOrderReceived and SalesOrderReceivableRequested with FX fallback`() {
        val placedAt = LocalDateTime.of(2026, 12, 15, 9, 0, 0)
        val orderEvent = PlatformOrderReceived(
            aggregateId = "PO-100",
            payload = PlatformOrderPayload(
                salesOrderCode = "SO-100",
                platformOrderNo = "PO-100",
                salesPlatform = SalesPlatform.AMAZON,
                shopCode = "AMZ-US",
                placedAt = placedAt,
                items = listOf(
                    PlatformOrderItemPayload("PSKU-A", 2, BigDecimal("25.50")),
                    PlatformOrderItemPayload("PSKU-B", 1, BigDecimal("49.00")),
                ),
            ),
        )
        val orderFact = orderTranslator.translatePlatformOrder(orderEvent)
        assertEquals(LocalDate.of(2026, 12, 15), orderFact.statDate)
        assertEquals("AMAZON", orderFact.salesPlatform)
        assertEquals("AMZ-US", orderFact.shopCode)
        assertEquals(BigDecimal("51.0000"), orderFact.items[0].amountBase)
        assertEquals(BigDecimal("49.0000"), orderFact.items[1].amountBase)

        // amountBase=null 时按 amount * exchangeRate 折算
        val recEvent = SalesOrderReceivableRequested(
            aggregateId = "SO-100",
            payload = SettlementItemPayload(
                itemCode = "SI-REC-1",
                direction = SettlementDirection.RECEIVABLE,
                counterpartyType = CounterpartyType.CUSTOMER,
                counterpartyCode = "CUST-1",
                sourceType = SettlementSourceType.SALES_ORDER,
                sourceCode = "SO-100",
                amount = BigDecimal("100.00"),
                currencyCode = "USD",
                exchangeRate = BigDecimal("7.25"),
                amountBase = null,
                taxAmount = BigDecimal("10.00"),
            ),
        )
        val recFact = orderTranslator.translateSalesOrderReceivable(recEvent)
        assertEquals(BigDecimal("725.0000"), recFact.amountBase)
        assertEquals(BigDecimal("72.5000"), recFact.taxAmountBase)
        assertEquals("USD", recFact.currencyCode)
    }

    @Test
    fun `order translator rejects blank fields and negative quantities`() {
        val badOrder = PlatformOrderReceived(
            aggregateId = "PO-BAD",
            payload = PlatformOrderPayload(
                salesOrderCode = "SO-BAD",
                platformOrderNo = "PO-BAD",
                salesPlatform = SalesPlatform.SHOPIFY,
                shopCode = "  ",
                placedAt = LocalDateTime.now(),
                items = emptyList(),
            ),
        )
        assertEquals(
            BusinessException.STATS_FACT_TRANSLATION_FAILED,
            assertThrows(BusinessException::class.java) { orderTranslator.translatePlatformOrder(badOrder) }.code,
        )

        val negativeQty = PlatformOrderReceived(
            aggregateId = "PO-NEG",
            payload = PlatformOrderPayload(
                salesOrderCode = "SO-NEG",
                platformOrderNo = "PO-NEG",
                salesPlatform = SalesPlatform.SHOPIFY,
                shopCode = "SPF-1",
                placedAt = LocalDateTime.now(),
                items = listOf(PlatformOrderItemPayload("PSKU-1", -1, BigDecimal.ONE)),
            ),
        )
        assertEquals(
            BusinessException.STATS_FACT_TRANSLATION_FAILED,
            assertThrows(BusinessException::class.java) { orderTranslator.translatePlatformOrder(negativeQty) }.code,
        )
    }

    @Test
    fun `inventory cost translator classifies all 12 CostLedgerEntryType values`() {
        val expected = mapOf(
            CostLedgerEntryType.SALES_OUTBOUND to CostMovementCategory.COGS,
            CostLedgerEntryType.PURCHASE_INBOUND to CostMovementCategory.PURCHASE_IN,
            CostLedgerEntryType.PURCHASE_RETURN_OUT to CostMovementCategory.RETURN_OUT,
            CostLedgerEntryType.RED_REVERSAL to CostMovementCategory.ADJUSTMENT,
            CostLedgerEntryType.BLUE_DEDUCTION to CostMovementCategory.ADJUSTMENT,
            CostLedgerEntryType.BLUE_SUPPLEMENT to CostMovementCategory.ADJUSTMENT,
            CostLedgerEntryType.MANUAL_REVALUATION to CostMovementCategory.ADJUSTMENT,
            CostLedgerEntryType.TRANSFER_OUT to CostMovementCategory.OTHER,
            CostLedgerEntryType.TRANSFER_IN to CostMovementCategory.OTHER,
            CostLedgerEntryType.RETURN_INBOUND to CostMovementCategory.OTHER,
            CostLedgerEntryType.STOCK_ADJUST_IN to CostMovementCategory.OTHER,
            CostLedgerEntryType.STOCK_ADJUST_OUT to CostMovementCategory.OTHER,
        )
        assertEquals(CostLedgerEntryType.entries.size, expected.size)

        for ((entryType, expectedCategory) in expected) {
            val event = InventoryCostChanged(
                aggregateId = "WH-1:SKU-1",
                payload = InventoryCostChangedPayload(
                    warehouseCode = "WH-1",
                    skuCode = "SKU-1",
                    ledgerCode = "CL-${entryType.name}",
                    ledgerSeq = 5L,
                    entryType = entryType,
                    onHandQtyAfter = 10,
                    totalCostBaseAfter = BigDecimal("100.5"),
                    movingAvgUnitCostAfter = BigDecimal("10.05"),
                    projectionEpoch = 1L,
                    snapshotVersion = 5L,
                    qtyDelta = -2,
                    costDeltaBase = BigDecimal("-20.1"),
                ),
            )
            val fact = costTranslator.translateInventoryCostChanged(event)
            assertEquals(expectedCategory, fact.category)
            assertEquals(BigDecimal("-20.1000"), fact.costDeltaBase)
            assertEquals(BigDecimal("10.050000"), fact.snapshotAfter?.movingAvgUnitCost)
        }

        val negativeSeq = InventoryCostChanged(
            aggregateId = "WH-1:SKU-1",
            payload = InventoryCostChangedPayload(
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                ledgerCode = "CL-BAD",
                ledgerSeq = -1L,
                entryType = CostLedgerEntryType.SALES_OUTBOUND,
                onHandQtyAfter = 0,
                totalCostBaseAfter = BigDecimal.ZERO,
                movingAvgUnitCostAfter = BigDecimal.ZERO,
                projectionEpoch = 1L,
                snapshotVersion = 0L,
            ),
        )
        assertEquals(
            BusinessException.STATS_FACT_TRANSLATION_FAILED,
            assertThrows(BusinessException::class.java) { costTranslator.translateInventoryCostChanged(negativeSeq) }.code,
        )
    }

    @Test
    fun `settlement translator handles inbound, return abs, adjustments sign, freight, and rejects unsupported sourceType`() {
        fun item(sourceType: SettlementSourceType, amountBase: BigDecimal, code: String = "SI-1") = SettlementItemPayload(
            itemCode = code,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            sourceType = sourceType,
            sourceCode = "SRC-1",
            amount = amountBase,
            amountBase = amountBase,
        )

        val inbound = settlementTranslator.translatePurchaseInbound(
            PurchaseInboundSettlementRequested("SRC-1", item(SettlementSourceType.PURCHASE_INBOUND, BigDecimal("500"))),
        )
        assertEquals(ProcurementFactType.INBOUND, inbound.procurementType)
        assertEquals(BigDecimal("500.0000"), inbound.amountBase)

        val ret = settlementTranslator.translatePurchaseReturn(
            PurchaseReturnSettlementRequested("SRC-2", item(SettlementSourceType.PURCHASE_RETURN, BigDecimal("-120"))),
        )
        assertEquals(ProcurementFactType.RETURN, ret.procurementType)
        assertEquals(BigDecimal("120.0000"), ret.amountBase)

        val extraReversal = settlementTranslator.translateSettlementAdjustment(
            SettlementAdjustmentRequested("SRC-3", item(SettlementSourceType.PURCHASE_EXTRA_COST, BigDecimal("-30"))),
        )
        assertEquals(ProcurementFactType.EXTRA_COST, extraReversal.procurementType)
        assertEquals(BigDecimal("-30.0000"), extraReversal.amountBase)

        val priceAdjust = settlementTranslator.translateSettlementAdjustment(
            SettlementAdjustmentRequested("SRC-4", item(SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT, BigDecimal("45.25"))),
        )
        assertEquals(ProcurementFactType.PRICE_ADJUST, priceAdjust.procurementType)
        assertEquals(BigDecimal("45.2500"), priceAdjust.amountBase)

        val freight = settlementTranslator.translateShipmentFreight(
            ShipmentFreightSettlementRequested("MPS-1", item(SettlementSourceType.SHIPMENT_FREIGHT, BigDecimal("88.8"))),
        )
        assertEquals("SUP-1", freight.carrierCode)
        assertEquals(BigDecimal("88.8000"), freight.amountBase)

        val unsupported = SettlementAdjustmentRequested("SRC-BAD", item(SettlementSourceType.SALES_ORDER, BigDecimal("10")))
        assertEquals(
            BusinessException.STATS_FACT_TRANSLATION_FAILED,
            assertThrows(BusinessException::class.java) { settlementTranslator.translateSettlementAdjustment(unsupported) }.code,
        )
    }

    @Test
    fun `fulfillment translator maps ShipmentCompleted and TransferCompleted`() {
        val shipment = ShipmentCompleted(
            aggregateId = "MPS-1",
            payload = ShipmentCompletedPayload(
                shipmentCode = "MPS-1",
                destinationWarehouseCode = "WH-US",
                boxes = listOf(
                    ShipmentBoxPayload("BOX-1", "TO-1", listOf(TransferItemSnapshot("SKU-1", 4), TransferItemSnapshot("SKU-2", 6))),
                ),
                freight = BigDecimal("20.00"),
                freightCurrency = "USD",
                freightExchangeRate = BigDecimal("7.2"),
            ),
        )
        val shipmentFact = fulfillmentTranslator.translateShipmentCompleted(shipment)
        assertEquals(FulfillmentMilestoneType.SHIPMENT_COMPLETED, shipmentFact.milestoneType)
        assertEquals(10, shipmentFact.itemsQty)
        assertEquals(BigDecimal("144.0000"), shipmentFact.headFreightBase)

        val transfer = TransferCompleted(
            aggregateId = "TO-2",
            payload = TransferCompletedPayload(
                transferOrderCode = "TO-2",
                fromWarehouseCode = "WH-CN",
                toWarehouseCode = "WH-US",
                items = listOf(TransferItemSnapshot("SKU-1", 15)),
            ),
        )
        val transferFact = fulfillmentTranslator.translateTransferCompleted(transfer)
        assertEquals(FulfillmentMilestoneType.TRANSFER_COMPLETED, transferFact.milestoneType)
        assertEquals(15, transferFact.itemsQty)
        assertEquals(BigDecimal("0.0000"), transferFact.headFreightBase)
    }
}
