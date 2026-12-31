package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.settlement.dto.AgingAnalysisResponse
import cc.miaooo.waves.settlement.dto.CounterpartyCreditTermResponse
import cc.miaooo.waves.settlement.dto.ReconciliationExportViewResponse
import cc.miaooo.waves.settlement.dto.ReconciliationStatementResponse
import cc.miaooo.waves.settlement.service.CounterpartyCreditTermService
import cc.miaooo.waves.settlement.service.ReconciliationStatementService
import cc.miaooo.waves.settlement.service.SettlementOrderService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal
import java.time.LocalDate

@ExtendWith(MockitoExtension::class)
class SettlementFinanceControllersTest {

    @Mock private lateinit var creditTermService: CounterpartyCreditTermService
    @Mock private lateinit var statementService: ReconciliationStatementService
    @Mock private lateinit var orderService: SettlementOrderService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
            CounterpartyCreditTermController(creditTermService),
            ReconciliationStatementController(statementService),
            SettlementOrderController(orderService),
        )
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    @Test
    fun `credit term, aging, reconciliation, and export-view endpoints respond properly`() {
        val termResp = CounterpartyCreditTermResponse(
            id = 1L,
            termCode = "CT-1",
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            termType = CreditTermType.NET_DAYS,
            netDays = 30,
            cutoffDay = null,
            paymentDay = null,
            defaultCurrency = "USD",
            creditLimitBase = null,
            status = 1,
        )
        `when`(creditTermService.list(null, null, null, 0, 20)).thenReturn(PageResponse(listOf(termResp), 1L, 0, 20))
        mockMvc.perform(get("/api/credit-term"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].termCode").value("CT-1"))

        val asOf = LocalDate.of(2026, 12, 19)
        `when`(orderService.getAgingAnalysis(asOf, SettlementDirection.PAYABLE, null)).thenReturn(
            AgingAnalysisResponse(asOf, SettlementDirection.PAYABLE, null, 0, BigDecimal.ZERO, emptyList(), emptyList()),
        )
        mockMvc.perform(get("/api/settlement-order/aging?asOfDate=2026-12-19&direction=PAYABLE"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))

        `when`(orderService.listAgingRows(asOf, null, null, 0, 200)).thenReturn(
            PageResponse(emptyList(), 0L, 0, 200),
        )
        mockMvc.perform(get("/api/settlement-order/aging/rows?asOfDate=2026-12-19"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(0))

        val stmtResp = ReconciliationStatementResponse(
            id = 1L,
            statementCode = "RCS-1",
            settlementOrderCode = "SO-1",
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            counterpartyName = "Sup 1",
            currencyCode = "CNY",
            periodStart = LocalDate.of(2026, 12, 1),
            periodEnd = LocalDate.of(2026, 12, 31),
            systemAmount = BigDecimal("100.0000"),
            counterpartyAmount = null,
            discrepancyAmount = BigDecimal.ZERO,
            status = ReconciliationStatus.DRAFT,
            sentAt = null,
            confirmedAt = null,
            confirmedBy = null,
            remark = null,
            discrepancies = emptyList(),
            createdAt = null,
            updatedAt = null,
        )
        `when`(statementService.list(null, null, null, 0, 20)).thenReturn(PageResponse(listOf(stmtResp), 1L, 0, 20))
        mockMvc.perform(get("/api/reconciliation-statement"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].statementCode").value("RCS-1"))

        `when`(statementService.send("RCS-1")).thenReturn(stmtResp.copy(status = ReconciliationStatus.SENT))
        mockMvc.perform(put("/api/reconciliation-statement/code/RCS-1/send"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.status").value("SENT"))

        `when`(statementService.getExportView("RCS-1")).thenReturn(
            ReconciliationExportViewResponse(
                statementCode = "RCS-1",
                summary = emptyList(),
                items = emptyList(),
                discrepancies = emptyList(),
            ),
        )
        mockMvc.perform(get("/api/reconciliation-statement/code/RCS-1/export-view"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.statementCode").value("RCS-1"))

        `when`(statementService.getByCode("RCS-1")).thenReturn(stmtResp)
        mockMvc.perform(get("/api/reconciliation-statement/code/RCS-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.statementCode").value("RCS-1"))

        `when`(statementService.cancel("RCS-1")).thenReturn(stmtResp.copy(status = ReconciliationStatus.CANCELLED))
        mockMvc.perform(put("/api/reconciliation-statement/code/RCS-1/cancel"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.status").value("CANCELLED"))

        `when`(creditTermService.getByCode("CT-1")).thenReturn(termResp)
        mockMvc.perform(get("/api/credit-term/code/CT-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.termCode").value("CT-1"))
    }
}
