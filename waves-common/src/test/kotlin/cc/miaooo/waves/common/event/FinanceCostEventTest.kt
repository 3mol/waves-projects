package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.common.enum.DiscrepancyResolution
import cc.miaooo.waves.common.enum.DiscrepancyType
import cc.miaooo.waves.common.enum.ExchangeRateSource
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.exception.BusinessException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier
import java.math.BigDecimal

/**
 * 财务公共契约单测（阶段 3 第 3 站）：
 * 新增 3 类领域事件的 JSON 往返、既有事件 Payload 的向后兼容扩展、共享枚举条目与错误码契约。
 */
@Tag("finance")
class FinanceCostEventTest {

    /** 与消费方 ObjectMapper 配置一致：JavaTimeModule + ISO-8601 字符串。 */
    private val mapper = jacksonObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

    @Test
    @DisplayName("PurchaseCostAdjusted 事件 JSON 字段形状固定且可无损反序列化")
    fun purchaseCostAdjustedRoundTrip() {
        val event = PurchaseCostAdjusted(
            aggregateId = "WH-SH-1:SKU-1",
            payload = PurchaseCostAdjustedPayload(
                adjustmentCode = "PPA-2026-0001",
                purchaseOrderCode = "PO-1",
                receiveOrderCode = "RO-1",
                sourceInboundCode = "IB-RO-1",
                warehouseCode = "WH-SH-1",
                skuCode = "SKU-1",
                adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
                snapshotMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
                originalBatchQty = 100,
                deltaQty = 0,
                deltaCostBase = BigDecimal("-1500.0000"),
                reasonCode = "SUPPLIER_DISCOUNT",
                reasonDetail = "供应商事后折让",
                operatorId = "U-1001",
            ),
        )

        val json = mapper.writeValueAsString(event)
        val tree = mapper.readTree(json)

        assertThat(tree["eventId"].asText()).isEqualTo(event.eventId)
        assertThat(tree["aggregateId"].asText()).isEqualTo("WH-SH-1:SKU-1")
        assertThat(fieldNames(tree["payload"])).containsExactly(
            "adjustmentCode", "purchaseOrderCode", "receiveOrderCode", "sourceInboundCode",
            "warehouseCode", "skuCode", "adjustmentType", "snapshotMode", "originalBatchQty",
            "deltaQty", "deltaCostBase", "reasonCode", "reasonDetail", "operatorId",
        )
        assertThat(tree["payload"]["adjustmentType"].asText()).isEqualTo("BLUE_DEDUCTION")
        assertThat(tree["payload"]["snapshotMode"].asText()).isEqualTo("PROSPECTIVE_CURRENT")
        assertThat(tree["payload"]["deltaCostBase"].decimalValue()).isEqualByComparingTo("-1500.0000")

        val restored = mapper.readValue(json, PurchaseCostAdjusted::class.java)
        assertThat(restored.aggregateId).isEqualTo(event.aggregateId)
        assertThat(restored.payload).isEqualTo(event.payload)
    }

    @Test
    @DisplayName("SettlementAdjustmentRequested 事件复用 SettlementItemPayload 并可无损反序列化")
    fun settlementAdjustmentRequestedRoundTrip() {
        val event = SettlementAdjustmentRequested(
            aggregateId = "PPA-2026-0001",
            payload = SettlementItemPayload(
                itemCode = "SI-ADJ-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                sourceType = SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT,
                sourceCode = "PPA-2026-0001",
                amount = BigDecimal("-300.00"),
                currencyCode = "USD",
                exchangeRate = BigDecimal("7.200000"),
                amountBase = BigDecimal("-2160.0000"),
                taxAmount = BigDecimal("-34.51"),
            ),
        )

        val json = mapper.writeValueAsString(event)
        val tree = mapper.readTree(json)

        assertThat(tree["aggregateId"].asText()).isEqualTo("PPA-2026-0001")
        assertThat(tree["payload"]["sourceType"].asText()).isEqualTo("PURCHASE_PRICE_ADJUSTMENT")
        assertThat(tree["payload"]["currencyCode"].asText()).isEqualTo("USD")
        assertThat(tree["payload"]["exchangeRate"].decimalValue()).isEqualByComparingTo("7.200000")
        assertThat(tree["payload"]["amountBase"].decimalValue()).isEqualByComparingTo("-2160.0000")
        assertThat(tree["payload"]["taxAmount"].decimalValue()).isEqualByComparingTo("-34.51")

        val restored = mapper.readValue(json, SettlementAdjustmentRequested::class.java)
        assertThat(restored.aggregateId).isEqualTo(event.aggregateId)
        assertThat(restored.payload).isEqualTo(event.payload)
    }

    @Test
    @DisplayName("InventoryCostChanged 事件 JSON 字段形状固定且可无损反序列化")
    fun inventoryCostChangedRoundTrip() {
        val event = InventoryCostChanged(
            aggregateId = "WH-SH-1:SKU-1",
            payload = InventoryCostChangedPayload(
                warehouseCode = "WH-SH-1",
                skuCode = "SKU-1",
                ledgerCode = "CL-20261213-000001",
                ledgerSeq = 3L,
                entryType = CostLedgerEntryType.RED_REVERSAL,
                onHandQtyAfter = 60,
                totalCostBaseAfter = BigDecimal("6000.0000"),
                movingAvgUnitCostAfter = BigDecimal("100.000000"),
                projectionEpoch = 2L,
                snapshotVersion = 4L,
            ),
        )

        val json = mapper.writeValueAsString(event)
        val tree = mapper.readTree(json)

        assertThat(fieldNames(tree["payload"])).containsExactly(
            "warehouseCode", "skuCode", "ledgerCode", "ledgerSeq", "entryType", "onHandQtyAfter",
            "totalCostBaseAfter", "movingAvgUnitCostAfter", "projectionEpoch", "snapshotVersion",
            "qtyDelta", "costDeltaBase",
        )
        assertThat(tree["payload"]["entryType"].asText()).isEqualTo("RED_REVERSAL")
        assertThat(tree["payload"]["ledgerSeq"].asLong()).isEqualTo(3L)
        assertThat(tree["payload"]["snapshotVersion"].asLong()).isEqualTo(4L)

        val restored = mapper.readValue(json, InventoryCostChanged::class.java)
        assertThat(restored.aggregateId).isEqualTo(event.aggregateId)
        assertThat(restored.payload).isEqualTo(event.payload)
    }

    @Test
    @DisplayName("SettlementItemPayload 旧版 JSON 缺少币种、汇率、本位币与税额字段时回退默认值")
    fun settlementItemPayloadLegacyJsonFallsBackToDefaults() {
        // 升级前生产方（waves-purchase / waves-logistics / waves-order）落盘的事件形状
        val legacyJson = """
            {
              "eventId": "0b1f0d2e-6c3a-4a55-9d0e-7f1a2b3c4d5e",
              "occurredAt": "2026-12-13T10:00:00",
              "aggregateId": "SI-LEGACY-1",
              "payload": {
                "itemCode": "SI-LEGACY-1",
                "direction": "PAYABLE",
                "counterpartyType": "SUPPLIER",
                "counterpartyCode": "SUP-1",
                "sourceType": "PURCHASE_INBOUND",
                "sourceCode": "IB-RO-1",
                "amount": 1200.50,
                "quantity": 10,
                "unitPrice": 120.05
              }
            }
        """.trimIndent()

        val restored = mapper.readValue(legacyJson, PurchaseInboundSettlementRequested::class.java)

        // 与老调用方按既有位置参数构造出的对象完全相等
        assertThat(restored.payload).isEqualTo(
            SettlementItemPayload(
                itemCode = "SI-LEGACY-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                sourceType = SettlementSourceType.PURCHASE_INBOUND,
                sourceCode = "IB-RO-1",
                amount = BigDecimal("1200.50"),
                quantity = BigDecimal("10"),
                unitPrice = BigDecimal("120.05"),
            ),
        )
        assertThat(restored.payload.currencyCode).isEqualTo("CNY")
        assertThat(restored.payload.exchangeRate).isEqualByComparingTo(BigDecimal.ONE)
        assertThat(restored.payload.amountBase).isNull()
        assertThat(restored.payload.taxAmount).isEqualByComparingTo(BigDecimal.ZERO)
    }

    @Test
    @DisplayName("ShipmentCompletedPayload 旧版 JSON 缺少运费字段时回退默认值")
    fun shipmentCompletedPayloadLegacyJsonFallsBackToDefaults() {
        // 升级前 waves-logistics deliverBox 发布的事件形状（不带头程运费）
        val legacyJson = """
            {
              "eventId": "0b1f0d2e-6c3a-4a55-9d0e-7f1a2b3c4d5e",
              "occurredAt": "2026-12-13T10:00:00",
              "aggregateId": "MPS-LEGACY-1",
              "payload": {
                "shipmentCode": "MPS-LEGACY-1",
                "destinationWarehouseCode": "WH-2",
                "boxes": [
                  {
                    "boxCode": "BOX-1",
                    "transferOrderCode": "TO-1",
                    "items": [{"skuCode": "SKU-1", "quantity": 3}]
                  }
                ]
              }
            }
        """.trimIndent()

        val restored = mapper.readValue(legacyJson, ShipmentCompleted::class.java)

        assertThat(restored.payload).isEqualTo(
            ShipmentCompletedPayload(
                shipmentCode = "MPS-LEGACY-1",
                destinationWarehouseCode = "WH-2",
                boxes = listOf(
                    ShipmentBoxPayload("BOX-1", "TO-1", listOf(TransferItemSnapshot("SKU-1", 3))),
                ),
            ),
        )
        assertThat(restored.payload.freight).isNull()
        assertThat(restored.payload.freightCurrency).isEqualTo("CNY")
        assertThat(restored.payload.freightExchangeRate).isNull()
    }

    @Test
    @DisplayName("扩展后的 SettlementItemPayload 与 ShipmentCompletedPayload 携带新字段时可无损往返")
    fun extendedPayloadsRoundTripWithNewFields() {
        val settlementPayload = SettlementItemPayload(
            itemCode = "SI-NEW-1",
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.LOGISTICS,
            counterpartyCode = "LOG-1",
            sourceType = SettlementSourceType.TRANSFER_FREIGHT,
            sourceCode = "MPS-1",
            amount = BigDecimal("88.00"),
            currencyCode = "EUR",
            exchangeRate = BigDecimal("7.850000"),
            taxAmount = BigDecimal("0.00"),
        )
        val shipmentPayload = ShipmentCompletedPayload(
            shipmentCode = "MPS-NEW-1",
            destinationWarehouseCode = "WH-2",
            boxes = listOf(ShipmentBoxPayload("BOX-1", "TO-1", listOf(TransferItemSnapshot("SKU-1", 3)))),
            freight = BigDecimal("88.00"),
            freightCurrency = "EUR",
            freightExchangeRate = BigDecimal("7.850000"),
        )

        val settlementRestored = roundTrip(
            SalesOrderReceivableRequested("SI-NEW-1", settlementPayload),
            SalesOrderReceivableRequested::class.java,
        )
        val shipmentRestored = roundTrip(ShipmentCompleted("MPS-NEW-1", shipmentPayload), ShipmentCompleted::class.java)

        // 可空的 amountBase 显式传 null 往返后仍为 null
        assertThat(settlementRestored.payload).isEqualTo(settlementPayload)
        assertThat(settlementRestored.payload.amountBase).isNull()
        assertThat(shipmentRestored.payload).isEqualTo(shipmentPayload)
        assertThat(shipmentRestored.payload.freight).isEqualByComparingTo("88.00")
    }

    @Test
    @DisplayName("新增财务共享枚举的条目、顺序、按名反查与中文描述均符合规划")
    fun financeEnumsContainPlannedEntries() {
        assertEnumEntries<CostAllocationMethod>("BY_AMOUNT", "BY_QUANTITY", "BY_WEIGHT")
        assertEnumEntries<CostAdjustmentType>("RED_REVERSAL", "BLUE_DEDUCTION", "BLUE_SUPPLEMENT", "MANUAL_REVALUATION")
        assertEnumEntries<CostAdjustmentMode>("PROSPECTIVE_CURRENT", "RETROACTIVE_REPLAY")
        assertEnumEntries<CostSnapshotAllocationStrategy>("PROPORTIONAL_ON_HAND", "ABSORB_ALL_WITH_FLOOR")
        assertEnumEntries<AccountingPeriodStatus>("OPEN", "CLOSING", "CLOSED")
        assertEnumEntries<CreditTermType>("PREPAID", "NET_DAYS", "MONTHLY_CLOSE")
        assertEnumEntries<ReconciliationStatus>("DRAFT", "SENT", "DISPUTED", "CONFIRMED", "CANCELLED")
        assertEnumEntries<DiscrepancyType>("PRICE_DIFF", "QTY_DIFF", "MISSING_ITEM", "EXTRA_ITEM", "OTHER")
        assertEnumEntries<DiscrepancyResolution>("ADJUST_SETTLEMENT", "DEFER_NEXT_PERIOD", "REJECTED")
        assertEnumEntries<ExchangeRateSource>("MANUAL", "SYSTEM_SEED", "IDENTITY")
        assertEnumEntries<CostLedgerEntryType>(
            "PURCHASE_INBOUND", "SALES_OUTBOUND", "PURCHASE_RETURN_OUT", "TRANSFER_OUT", "TRANSFER_IN",
            "RETURN_INBOUND", "STOCK_ADJUST_IN", "STOCK_ADJUST_OUT", "RED_REVERSAL", "BLUE_DEDUCTION",
            "BLUE_SUPPLEMENT", "MANUAL_REVALUATION",
        )
        assertEnumEntries<CostVarianceType>(
            "MISSING_COST_BASIS", "PURCHASE_RETURN_VARIANCE", "SOLD_PORTION_VARIANCE",
            "NEGATIVE_FLOOR_VARIANCE", "ZERO_STOCK_VARIANCE", "RETROACTIVE_COGS_ADJUSTMENT",
        )

        listOf(
            CostAllocationMethod::class, CostAdjustmentType::class, CostAdjustmentMode::class,
            CostSnapshotAllocationStrategy::class, AccountingPeriodStatus::class, CreditTermType::class,
            ReconciliationStatus::class, DiscrepancyType::class, DiscrepancyResolution::class,
            CostLedgerEntryType::class, CostVarianceType::class, ExchangeRateSource::class,
        ).forEach { type -> assertDescriptionsNotBlank(type.java) }
    }

    @Test
    @DisplayName("既有 SettlementSourceType 与 InventoryTxType 仅在末尾追加条目，原条目与顺序不变")
    fun extendedEnumsAppendNewEntriesAtTail() {
        assertEnumEntries<SettlementSourceType>(
            "PURCHASE_INBOUND", "PURCHASE_RETURN", "SHIPMENT_FREIGHT", "SALES_ORDER",
            "PURCHASE_EXTRA_COST", "PURCHASE_PRICE_ADJUSTMENT", "TRANSFER_FREIGHT", "MANUAL_ADJUSTMENT",
        )
        assertEnumEntries<InventoryTxType>(
            "PURCHASE_INBOUND", "ORDER_LOCK", "ORDER_UNLOCK", "ORDER_OUTBOUND", "RETURN_INBOUND",
            "TRANSFER_IN", "TRANSFER_OUT", "TRANSFER_IN_TRANSIT", "ADJUSTMENT", "QUALITY_HOLD",
            "QUALITY_RELEASE", "PURCHASE_RETURN_OUT",
        )
    }

    @Test
    @DisplayName("BusinessException 错误码全量唯一，新增财务错误码取值与规划一致")
    fun businessErrorCodesAreUnique() {
        val codes = BusinessException::class.java.declaredFields
            .filter { it.type == Int::class.javaPrimitiveType && Modifier.isStatic(it.modifiers) }
            .associate { it.name to it.getInt(null) }

        assertThat(codes.values.distinct()).hasSize(codes.size)
        assertThat(codes).containsEntry("SETTLEMENT_CURRENCY_MISMATCH", 3011)
        assertThat(codes).containsEntry("RECONCILIATION_UNRESOLVED_DISCREPANCY", 3017)
        assertThat(codes).containsEntry("PURCHASE_COST_CHARGE_NOT_FOUND", 4015)
        assertThat(codes).containsEntry("PURCHASE_PRICE_ADJUSTMENT_INVALID", 4020)
        assertThat(codes).containsEntry("COST_SNAPSHOT_NOT_FOUND", 5044)
        assertThat(codes).containsEntry("COST_AUDIT_CHAIN_BROKEN", 5052)
        assertThat(codes).containsEntry("EXCHANGE_RATE_NOT_FOUND", 9108)
        assertThat(codes).containsEntry("EXCHANGE_RATE_INVALID", 9109)
    }

    private fun <T : DomainEvent<String, *>> roundTrip(event: T, type: Class<T>): T =
        mapper.readValue(mapper.writeValueAsString(event), type)

    private fun fieldNames(node: JsonNode): List<String> = node.fieldNames().asSequence().toList()

    private inline fun <reified T : Enum<T>> assertEnumEntries(vararg expectedNames: String) {
        val constants = T::class.java.enumConstants.orEmpty()
        assertThat(constants.map { it.name }).containsExactly(*expectedNames)
        expectedNames.forEach { name ->
            // 走 Kotlin 生成的 valueOf（Jackson 反序列化枚举使用的同一路径），确保每个规划条目可按名反查
            val constant = T::class.java.getDeclaredMethod("valueOf", String::class.java).invoke(null, name)
            assertThat(constant).isNotNull
        }
    }

    private fun assertDescriptionsNotBlank(type: Class<*>) {
        val descriptions = type.enumConstants.orEmpty().map { type.getMethod("getDescription").invoke(it) as String }
        assertThat(descriptions).isNotEmpty().allMatch { it.isNotBlank() }
    }
}
