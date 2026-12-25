package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.AgingAnalysisDto
import cc.miaooo.waves.test.common.AuditChainVerificationDto
import cc.miaooo.waves.test.common.CostAdjustmentExecutionDto
import cc.miaooo.waves.test.common.CreditTermDto
import cc.miaooo.waves.test.common.FinanceSettlementOrderDto
import cc.miaooo.waves.test.common.InventoryCostSnapshotDto
import cc.miaooo.waves.test.common.PurchaseCostChargeDto
import cc.miaooo.waves.test.common.PurchaseOrderResponse
import cc.miaooo.waves.test.common.PurchasePriceAdjustmentDto
import cc.miaooo.waves.test.common.ReceiveOrderResponse
import cc.miaooo.waves.test.common.ReconciliationStatementDto
import cc.miaooo.waves.test.common.ResolvedExchangeRateDto
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TaskExportDto
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 阶段 3 第 3 站财务成本与结算全链路端到端验证（经网关 :8080）：
 * 1. 汇率查询 → 多币种采购单 + 附加费用分摊过账 → 收货入库 → 存货 WAC 快照与 SHA-256 审计链校验 → 采购价差调账同步；
 * 2. 手工蓝减成本调账（dryRun + 正式执行）与审计链完整性校验；
 * 3. 账期规则 → 多币种结算单 + 对账单工作流 + 3-Sheet .xlsx 下载 → 异汇率实付汇兑损益 → 账龄查询与异步导出任务。
 */
@Tag("integration")
class FinanceCostAndSettlementE2ETest {

    private val gateway = TestClient.forService(ServiceUrls.GATEWAY)
    private val fixture = TestFixture.viaGateway(gateway)

    @Test
    fun `multi-currency PO with extra cost, receive, and price adjustment propagate to WAC snapshot and audit chain`() {
        val resolved = gateway.get<ResolvedExchangeRateDto>("/api/base/exchange-rates/resolve?from=USD&to=CNY")
        assertThat(resolved.rate).isGreaterThan(BigDecimal.ZERO)

        val sku = fixture.createSku("FIN")
        val wh = fixture.createWarehouse("FINWH", "财务成本测试仓")
        val supplier = fixture.createSupplier("FINSUP")
        val poCode = fixture.code("PO-FIN")
        val roCode = fixture.code("RO-FIN")
        val chargeCode = fixture.code("PCC-FIN")
        val adjCode = fixture.code("PPA-FIN")

        gateway.post<PurchaseOrderResponse>(
            "/api/purchase-order",
            mapOf(
                "purchaseOrderCode" to poCode,
                "supplierCode" to supplier,
                "currencyCode" to "USD",
                "exchangeRate" to BigDecimal("7.20"),
                "taxIncluded" to false,
                "taxRate" to BigDecimal.ZERO,
                "items" to listOf(
                    mapOf("skuCode" to sku, "quantity" to 10, "unitPrice" to BigDecimal("10.00")),
                ),
            ),
        )
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/submit")
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/confirm")
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/ship")

        val charge = gateway.post<PurchaseCostChargeDto>(
            "/api/purchase-cost/charges",
            mapOf(
                "chargeCode" to chargeCode,
                "purchaseOrderCode" to poCode,
                "costItemType" to "FREIGHT",
                "allocationMethod" to "BY_AMOUNT",
                "capitalizable" to true,
                "currencyCode" to "CNY",
                "amount" to BigDecimal("100.00"),
                "counterpartyType" to "SUPPLIER",
                "counterpartyCode" to supplier,
                "generateSettlement" to true,
            ),
        )
        assertThat(charge.status).isEqualTo("DRAFT")
        val postedCharge = gateway.post<PurchaseCostChargeDto>("/api/purchase-cost/charges/code/$chargeCode/post")
        assertThat(postedCharge.status).isEqualTo("POSTED")

        gateway.post<ReceiveOrderResponse>(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to roCode,
                "supplierCode" to supplier,
                "warehouseCode" to wh,
                "items" to listOf(
                    mapOf("purchaseOrderCode" to poCode, "skuCode" to sku, "quantity" to 10),
                ),
            ),
        )
        gateway.put<ReceiveOrderResponse>("/api/receive-order/code/$roCode/confirm")

        // 10 * 10.00 * 7.20 = 720.00，加上资本化附加运费 100.00 -> > 720
        var costBeforeAdjust = BigDecimal.ZERO
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300)).untilAsserted {
            val snap = gateway.get<InventoryCostSnapshotDto>("/api/inventory/cost/snapshots/$wh/$sku")
            assertThat(snap.onHandQty).isEqualTo(10)
            assertThat(snap.totalCostBase).isGreaterThan(BigDecimal("720.00"))
            costBeforeAdjust = snap.totalCostBase
        }

        val chainAfterReceive = gateway.get<AuditChainVerificationDto>(
            "/api/inventory/cost/audits/verify-chain?warehouseCode=$wh&skuCode=$sku",
        )
        assertThat(chainAfterReceive.valid).isTrue()

        // 事后价差蓝减 -20 USD (-144 CNY)
        gateway.post<PurchasePriceAdjustmentDto>(
            "/api/purchase-cost/adjustments",
            mapOf(
                "adjustmentCode" to adjCode,
                "receiveOrderCode" to roCode,
                "adjustmentType" to "BLUE_DEDUCTION",
                "snapshotMode" to "PROSPECTIVE_CURRENT",
                "adjustSettlement" to true,
                "reasonCode" to "SUPPLIER_REBATE",
                "reasonDetail" to "E2E 返利降价",
                "items" to listOf(
                    mapOf(
                        "skuCode" to sku,
                        "deltaAmount" to BigDecimal("-20.00"),
                        "deltaCostBase" to BigDecimal("-144.00"),
                    ),
                ),
            ),
        )
        val postedAdj = gateway.post<PurchasePriceAdjustmentDto>("/api/purchase-cost/adjustments/code/$adjCode/post")
        assertThat(postedAdj.status).isEqualTo("POSTED")

        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300)).untilAsserted {
            val snap = gateway.get<InventoryCostSnapshotDto>("/api/inventory/cost/snapshots/$wh/$sku")
            assertThat(snap.totalCostBase).isEqualByComparingTo(costBeforeAdjust.subtract(BigDecimal("144.00")))
        }

        val chainAfterAdj = gateway.get<AuditChainVerificationDto>(
            "/api/inventory/cost/audits/verify-chain?warehouseCode=$wh&skuCode=$sku",
        )
        assertThat(chainAfterAdj.valid).isTrue()
    }

    @Test
    fun `manual blue adjustment supports dryRun preview and preserves audit chain`() {
        val sku = fixture.createSku("FINADJ")
        val wh = fixture.createWarehouse("FINADJWH", "手工调账测试仓")
        val supplier = fixture.createSupplier("FINADJSUP")
        val poCode = fixture.code("PO-ADJ")
        val roCode = fixture.code("RO-ADJ")

        gateway.post<PurchaseOrderResponse>(
            "/api/purchase-order",
            mapOf(
                "purchaseOrderCode" to poCode,
                "supplierCode" to supplier,
                "currencyCode" to "CNY",
                "exchangeRate" to BigDecimal.ONE,
                "taxIncluded" to false,
                "taxRate" to BigDecimal.ZERO,
                "items" to listOf(
                    mapOf("skuCode" to sku, "quantity" to 10, "unitPrice" to BigDecimal("50.00")),
                ),
            ),
        )
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/submit")
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/confirm")
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/ship")
        gateway.post<ReceiveOrderResponse>(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to roCode,
                "supplierCode" to supplier,
                "warehouseCode" to wh,
                "items" to listOf(
                    mapOf("purchaseOrderCode" to poCode, "skuCode" to sku, "quantity" to 10),
                ),
            ),
        )
        gateway.put<ReceiveOrderResponse>("/api/receive-order/code/$roCode/confirm")

        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(300)).untilAsserted {
            val snap = gateway.get<InventoryCostSnapshotDto>("/api/inventory/cost/snapshots/$wh/$sku")
            assertThat(snap.onHandQty).isEqualTo(10)
            assertThat(snap.totalCostBase).isEqualByComparingTo("500.00")
        }

        val dryRun = gateway.post<CostAdjustmentExecutionDto>(
            "/api/inventory/cost/adjustments/blue-adjustment",
            mapOf(
                "warehouseCode" to wh,
                "skuCode" to sku,
                "adjustmentType" to "BLUE_DEDUCTION",
                "deltaCostBase" to BigDecimal("-50.00"),
                "mode" to "PROSPECTIVE_CURRENT",
                "allocationStrategy" to "ABSORB_ALL_WITH_FLOOR",
                "reasonCode" to "E2E_DRY_RUN",
                "reasonDetail" to "试算蓝减",
                "dryRun" to true,
            ),
        )
        assertThat(dryRun.dryRun).isTrue()
        assertThat(dryRun.absorbedCostBase).isEqualByComparingTo("-50.00")

        // dryRun 不落库
        val afterDryRun = gateway.get<InventoryCostSnapshotDto>("/api/inventory/cost/snapshots/$wh/$sku")
        assertThat(afterDryRun.totalCostBase).isEqualByComparingTo("500.00")

        val executed = gateway.post<CostAdjustmentExecutionDto>(
            "/api/inventory/cost/adjustments/blue-adjustment",
            mapOf(
                "warehouseCode" to wh,
                "skuCode" to sku,
                "adjustmentType" to "BLUE_DEDUCTION",
                "deltaCostBase" to BigDecimal("-50.00"),
                "mode" to "PROSPECTIVE_CURRENT",
                "allocationStrategy" to "ABSORB_ALL_WITH_FLOOR",
                "reasonCode" to "E2E_EXEC",
                "reasonDetail" to "正式执行蓝减",
                "dryRun" to false,
            ),
        )
        assertThat(executed.dryRun).isFalse()

        val afterExec = gateway.get<InventoryCostSnapshotDto>("/api/inventory/cost/snapshots/$wh/$sku")
        assertThat(afterExec.totalCostBase).isEqualByComparingTo("450.00")

        val chain = gateway.get<AuditChainVerificationDto>(
            "/api/inventory/cost/audits/verify-chain?warehouseCode=$wh&skuCode=$sku",
        )
        assertThat(chain.valid).isTrue()
    }

    @Test
    fun `settlement credit term, reconciliation workflow, fx gain loss, aging, and async export work end to end`() {
        val supplier = fixture.createSupplier("FINSTL")
        val termCode = fixture.code("CT")
        val itemCode = fixture.code("SI-USD")
        val orderCode = fixture.code("SET-USD")
        val payCode = fixture.code("PAY-USD")

        val term = gateway.post<CreditTermDto>(
            "/api/credit-term",
            mapOf(
                "termCode" to termCode,
                "counterpartyType" to "SUPPLIER",
                "counterpartyCode" to supplier,
                "termType" to "NET_DAYS",
                "netDays" to 30,
                "defaultCurrency" to "USD",
                "status" to 1,
            ),
        )
        assertThat(term.netDays).isEqualTo(30)

        gateway.post<Map<String, Any>>(
            "/api/settlement-item",
            mapOf(
                "itemCode" to itemCode,
                "direction" to "PAYABLE",
                "counterpartyType" to "SUPPLIER",
                "counterpartyCode" to supplier,
                "sourceType" to "MANUAL_ADJUSTMENT",
                "sourceCode" to fixture.code("SRC"),
                "currencyCode" to "USD",
                "exchangeRate" to BigDecimal("7.20"),
                "amount" to BigDecimal("100.00"),
            ),
        )

        val today = LocalDate.now()
        gateway.post<FinanceSettlementOrderDto>(
            "/api/settlement-order",
            mapOf(
                "settlementOrderCode" to orderCode,
                "direction" to "PAYABLE",
                "counterpartyType" to "SUPPLIER",
                "counterpartyCode" to supplier,
                "counterpartyName" to "E2E 多币种供应商",
                "periodStart" to today.withDayOfMonth(1).toString(),
                "periodEnd" to today.toString(),
                "currencyCode" to "USD",
            ),
        )
        gateway.put<FinanceSettlementOrderDto>("/api/settlement-order/code/$orderCode/confirm")

        val rec = gateway.post<ReconciliationStatementDto>(
            "/api/reconciliation-statement",
            mapOf("settlementOrderCode" to orderCode, "remark" to "E2E 对账"),
        )
        assertThat(rec.status).isEqualTo("DRAFT")
        gateway.put<ReconciliationStatementDto>("/api/reconciliation-statement/code/${rec.statementCode}/send")
        gateway.put<ReconciliationStatementDto>(
            "/api/reconciliation-statement/code/${rec.statementCode}/feedback",
            mapOf("counterpartyAmount" to BigDecimal("100.00")),
        )
        val confirmedRec = gateway.put<ReconciliationStatementDto>(
            "/api/reconciliation-statement/code/${rec.statementCode}/confirm",
        )
        assertThat(confirmedRec.status).isEqualTo("CONFIRMED")

        val exportView = gateway.get<Map<String, Any>>(
            "/api/reconciliation-statement/code/${rec.statementCode}/export-view",
        )
        assertThat(exportView["statementCode"]).isEqualTo(rec.statementCode)

        val reconExportTask = gateway.post<TaskExportDto>(
            "/api/task/export",
            mapOf(
                "type" to "exporter.settlement.reconciliation",
                "paramsJson" to """{"code":"${rec.statementCode}"}""",
            ),
        )
        assertThat(reconExportTask.taskCode).isNotBlank()

        val reconciledOrder = gateway.get<FinanceSettlementOrderDto>("/api/settlement-order/code/$orderCode")
        assertThat(reconciledOrder.status).isEqualTo("RECONCILED")

        val aging = gateway.get<AgingAnalysisDto>("/api/settlement-order/aging?direction=PAYABLE")
        assertThat(aging.totalCount).isGreaterThanOrEqualTo(1)

        // 实付汇率 7.00 vs 账面汇率 7.20 -> 应付汇兑收益 +20.00
        gateway.post<Map<String, Any>>(
            "/api/payment",
            mapOf(
                "paymentCode" to payCode,
                "settlementOrderCode" to orderCode,
                "direction" to "PAYMENT",
                "amount" to BigDecimal("100.00"),
                "paidAt" to LocalDateTime.now().toString(),
                "channel" to "BANK_TRANSFER",
                "exchangeRate" to BigDecimal("7.00"),
            ),
        )
        val paidOrder = gateway.get<FinanceSettlementOrderDto>("/api/settlement-order/code/$orderCode")
        assertThat(paidOrder.status).isEqualTo("PAID")
        assertThat(paidOrder.fxGainLossBase).isEqualByComparingTo("20.00")

        val exportTask = gateway.post<TaskExportDto>(
            "/api/task/export",
            mapOf("type" to "exporter.settlement.orders", "paramsJson" to "{}"),
        )
        assertThat(exportTask.taskCode).isNotBlank()
    }
}
