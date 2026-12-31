package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.DiscrepancyResolution
import cc.miaooo.waves.common.enum.DiscrepancyType
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.dto.CounterpartyFeedbackRequest
import cc.miaooo.waves.settlement.dto.CreateReconciliationStatementRequest
import cc.miaooo.waves.settlement.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.dto.CreateSettlementOrderRequest
import cc.miaooo.waves.settlement.dto.ReconciliationDiscrepancyInput
import cc.miaooo.waves.settlement.dto.ResolveDiscrepancyRequest
import cc.miaooo.waves.settlement.repository.InMemoryCounterpartyCreditTermRepository
import cc.miaooo.waves.settlement.repository.InMemoryPaymentRepository
import cc.miaooo.waves.settlement.repository.InMemoryReconciliationStatementRepository
import cc.miaooo.waves.settlement.repository.InMemorySettlementItemRepository
import cc.miaooo.waves.settlement.repository.InMemorySettlementOrderRepository
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class ReconciliationStatementServiceTest {

    private lateinit var itemRepo: InMemorySettlementItemRepository
    private lateinit var orderRepo: InMemorySettlementOrderRepository
    private lateinit var statementRepo: InMemoryReconciliationStatementRepository
    private lateinit var itemService: SettlementItemService
    private lateinit var orderService: SettlementOrderService
    private lateinit var reconService: ReconciliationStatementService
    private lateinit var meterRegistry: SimpleMeterRegistry

    @BeforeEach
    fun setUp() {
        itemRepo = InMemorySettlementItemRepository()
        orderRepo = InMemorySettlementOrderRepository()
        statementRepo = InMemoryReconciliationStatementRepository()
        val paymentRepo = InMemoryPaymentRepository()
        val termRepo = InMemoryCounterpartyCreditTermRepository()
        meterRegistry = SimpleMeterRegistry()

        itemService = SettlementItemService(itemRepo)
        val dummyPaymentSvc = PaymentService(paymentRepo, org.mockito.Mockito.mock(SettlementOrderService::class.java))
        orderService = SettlementOrderService(orderRepo, itemService, dummyPaymentSvc, termRepo)
        reconService = ReconciliationStatementService(statementRepo, orderRepo, itemRepo, orderService, meterRegistry)
    }

    @Test
    fun `full workflow resolves ADJUST, DEFER, REJECT discrepancies, confirms statement, reconciles order, and returns export view`() {
        itemService.create(
            CreateSettlementItemRequest(
                itemCode = "SI-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                sourceType = SettlementSourceType.PURCHASE_INBOUND,
                sourceCode = "RO-1",
                amount = BigDecimal("1000.00"),
            ),
        )
        itemService.create(
            CreateSettlementItemRequest(
                itemCode = "SI-2",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                sourceType = SettlementSourceType.PURCHASE_INBOUND,
                sourceCode = "RO-2",
                amount = BigDecimal("200.00"),
            ),
        )
        val order = orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SO-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                counterpartyName = "供应商甲",
                periodStart = LocalDate.of(2026, 12, 1),
                periodEnd = LocalDate.of(2026, 12, 31),
            ),
        )
        orderService.confirm(order.settlementOrderCode)

        val stmt = reconService.create(CreateReconciliationStatementRequest("RCS-1", "SO-1", "初始对账"))
        assertThat(stmt.status).isEqualTo(ReconciliationStatus.DRAFT)
        assertThat(stmt.systemAmount).isEqualByComparingTo("1200.0000")

        reconService.send("RCS-1")
        val disputed = reconService.recordCounterpartyFeedback(
            "RCS-1",
            CounterpartyFeedbackRequest(
                counterpartyAmount = BigDecimal("1050.00"),
                discrepancies = listOf(
                    ReconciliationDiscrepancyInput("RCD-ADJ", "RO-1", DiscrepancyType.PRICE_DIFF, BigDecimal("1000.00"), BigDecimal("1050.00")),
                    ReconciliationDiscrepancyInput("RCD-DEF", "RO-2", DiscrepancyType.QTY_DIFF, BigDecimal("200.00"), BigDecimal("0.00")),
                    ReconciliationDiscrepancyInput("RCD-REJ", null, DiscrepancyType.OTHER, BigDecimal("0.00"), BigDecimal("30.00")),
                ),
            ),
        )
        assertThat(disputed.status).isEqualTo(ReconciliationStatus.DISPUTED)

        // 存在未核销差异时禁止确认（3017）
        val unresolvedEx = assertThrows(BusinessException::class.java) { reconService.confirm("RCS-1") }
        assertThat(unresolvedEx.code).isEqualTo(BusinessException.RECONCILIATION_UNRESOLVED_DISCREPANCY)

        // 1. 调账 +50
        reconService.resolveDiscrepancy(
            "RCS-1", "RCD-ADJ", ResolveDiscrepancyRequest(DiscrepancyResolution.ADJUST_SETTLEMENT, "同意调增"),
        )
        // 2. 挂账下期释放 RO-2 (-200)
        reconService.resolveDiscrepancy(
            "RCS-1", "RCD-DEF", ResolveDiscrepancyRequest(DiscrepancyResolution.DEFER_NEXT_PERIOD, "下期再结"),
        )
        // 3. 驳回对方 30
        reconService.resolveDiscrepancy(
            "RCS-1", "RCD-REJ", ResolveDiscrepancyRequest(DiscrepancyResolution.REJECTED, "无依据驳回"),
        )

        val confirmed = reconService.confirm("RCS-1")
        assertThat(confirmed.status).isEqualTo(ReconciliationStatus.CONFIRMED)
        assertThat(confirmed.systemAmount).isEqualByComparingTo("1050.0000")
        assertThat(orderService.getByCode("SO-1").status).isEqualTo(SettlementOrderStatus.RECONCILED)
        assertThat(itemRepo.findByCode("SI-2")?.settlementOrderCode).isNull()

        // 导出视图校验 3 个页签数据
        val view = reconService.getExportView("RCS-1")
        assertThat(view.statementCode).isEqualTo("RCS-1")
        assertThat(view.summary).hasSize(13)
        assertThat(view.summary.associate { it.field to it.value })
            .containsEntry("状态", "CONFIRMED")
            .containsEntry("系统金额", "1050.0000")
        assertThat(view.items).hasSize(2) // RO-1 + adj item
        assertThat(view.discrepancies).hasSize(3)
    }
}
