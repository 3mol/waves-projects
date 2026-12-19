package cc.miaooo.waves.stats.fact

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.entity.StatsFactJournal
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

class StatsFactCodecTest {

    private val objectMapper = jacksonObjectMapper().findAndRegisterModules()
    private val codec = StatsFactCodec(objectMapper)
    private val now = LocalDateTime.of(2026, 12, 19, 10, 30, 0)
    private val today = LocalDate.of(2026, 12, 19)

    @Test
    fun `round-trips all six StatsFactEvent subtypes through journal`() {
        val facts = listOf(
            SalesOrderFact(
                eventId = "e-sales",
                sourceTopic = "PlatformOrderReceived",
                aggregateId = "PO-1",
                occurredAt = now,
                statDate = today,
                salesOrderCode = "SO-1",
                platformOrderNo = "PO-1",
                salesPlatform = "AMAZON",
                shopCode = "AMZ-US",
                items = listOf(
                    SalesOrderItemFact("PSKU-1", 2, BigDecimal("49.5000"), BigDecimal("99.0000")),
                ),
            ),
            RevenueRecognizedFact(
                eventId = "e-rev",
                sourceTopic = "SalesOrderReceivableRequested",
                aggregateId = "SO-1",
                occurredAt = now,
                statDate = today,
                sourceCode = "SO-1",
                itemCode = "SI-1",
                counterpartyCode = "AMZ-US",
                amountBase = BigDecimal("198.0000"),
                currencyCode = "USD",
                taxAmountBase = BigDecimal("10.0000"),
            ),
            CostMovementFact(
                eventId = "e-cost",
                sourceTopic = "InventoryCostChanged",
                aggregateId = "WH-1:SKU-1",
                occurredAt = now,
                statDate = today,
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                ledgerCode = "CL-1",
                ledgerSeq = 7L,
                entryType = "SALES_OUTBOUND",
                category = CostMovementCategory.COGS,
                qtyDelta = -2,
                costDeltaBase = BigDecimal("-60.0000"),
                snapshotAfter = InventorySnapshotAfter(
                    onHandQty = 18,
                    totalCostBase = BigDecimal("540.0000"),
                    movingAvgUnitCost = BigDecimal("30.000000"),
                    ledgerSeq = 7L,
                    projectionEpoch = 1L,
                    snapshotVersion = 7L,
                ),
            ),
            ProcurementFact(
                eventId = "e-proc",
                sourceTopic = "PurchaseInboundSettlementRequested",
                aggregateId = "RO-1",
                occurredAt = now,
                statDate = today,
                supplierCode = "SUP-1",
                sourceCode = "RO-1",
                itemCode = "SI-RO-1",
                procurementType = ProcurementFactType.INBOUND,
                amountBase = BigDecimal("500.0000"),
            ),
            FreightExpenseFact(
                eventId = "e-fr",
                sourceTopic = "ShipmentFreightSettlementRequested",
                aggregateId = "MPS-1",
                occurredAt = now,
                statDate = today,
                carrierCode = "CAR-1",
                sourceCode = "MPS-1",
                itemCode = "SI-FR-1",
                amountBase = BigDecimal("35.0000"),
                currencyCode = "CNY",
            ),
            FulfillmentMilestoneFact(
                eventId = "e-ful",
                sourceTopic = "ShipmentCompleted",
                aggregateId = "MPS-1",
                occurredAt = now,
                statDate = today,
                milestoneType = FulfillmentMilestoneType.SHIPMENT_COMPLETED,
                referenceCode = "MPS-1",
                destinationWarehouseCode = "WH-2",
                completedCount = 1,
                itemsQty = 12,
                headFreightBase = BigDecimal("88.0000"),
            ),
        )

        for (fact in facts) {
            val journal = codec.toJournal(fact)
            assertEquals(fact.eventId, journal.eventId)
            assertEquals(fact.factType, journal.factType)
            assertEquals(fact.sourceTopic, journal.sourceTopic)
            assertEquals(fact.statDate, journal.statDate)
            val decoded = codec.fromJournal(journal)
            assertEquals(fact, decoded)
        }
    }

    @Test
    fun `rejects unknown factType and corrupted payload with 9204`() {
        val unknown = StatsFactJournal().apply {
            eventId = "e-bad"
            factType = "UNKNOWN_TYPE"
            factPayloadJson = "{}"
        }
        val ex1 = assertThrows(BusinessException::class.java) { codec.fromJournal(unknown) }
        assertEquals(BusinessException.STATS_FACT_TRANSLATION_FAILED, ex1.code)

        val corrupt = StatsFactJournal().apply {
            eventId = "e-corrupt"
            factType = SalesOrderFact.FACT_TYPE
            factPayloadJson = "{not-json"
        }
        val ex2 = assertThrows(BusinessException::class.java) { codec.fromJournal(corrupt) }
        assertEquals(BusinessException.STATS_FACT_TRANSLATION_FAILED, ex2.code)
    }
}
