package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.inventory.dto.BlueCostAdjustmentRequest
import cc.miaooo.waves.inventory.dto.CostAccountingPeriodResponse
import cc.miaooo.waves.inventory.dto.CostAdjustmentExecutionResponse
import cc.miaooo.waves.inventory.dto.CostSnapshotPreview
import cc.miaooo.waves.inventory.dto.InventoryCostPriceSnapshotResponse
import cc.miaooo.waves.inventory.dto.PriceSnapshotDiffResponse
import cc.miaooo.waves.inventory.dto.ProjectionRebuildResponse
import cc.miaooo.waves.inventory.entity.InventoryCostAuditLog
import cc.miaooo.waves.inventory.repository.InventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.service.CostAccountingPeriodService
import cc.miaooo.waves.inventory.service.InventoryCostAdjustmentService
import cc.miaooo.waves.inventory.service.InventoryCostAuditService
import cc.miaooo.waves.inventory.service.InventoryCostProjectionRebuilder
import cc.miaooo.waves.inventory.service.InventoryCostQueryService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

@ExtendWith(MockitoExtension::class)
class InventoryCostAdjustmentAndGovernanceControllerTest {

    @Mock private lateinit var adjustmentService: InventoryCostAdjustmentService
    @Mock private lateinit var projectionRebuilder: InventoryCostProjectionRebuilder
    @Mock private lateinit var periodService: CostAccountingPeriodService
    @Mock private lateinit var auditLogRepository: InventoryCostAuditLogRepository
    @Mock private lateinit var auditService: InventoryCostAuditService
    @Mock private lateinit var queryService: InventoryCostQueryService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
            InventoryCostAdjustmentController(adjustmentService, projectionRebuilder),
            InventoryCostGovernanceController(periodService, auditLogRepository, auditService),
            InventoryCostQueryController(queryService),
        )
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    @Test
    fun `adjustment, rebuild, period, audit, verify-chain, as-of, and diff endpoints respond correctly`() {
        val preview = CostSnapshotPreview(10, BigDecimal("900.0000"), BigDecimal("90.000000"), 2L, 1L)
        val execResp = CostAdjustmentExecutionResponse(
            dryRun = false,
            adjustmentCode = "CADJ-1",
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
            adjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
            deltaQty = 0,
            deltaCostBase = BigDecimal("-100.0000"),
            absorbedCostBase = BigDecimal("-100.0000"),
            before = CostSnapshotPreview(10, BigDecimal("1000.0000"), BigDecimal("100.000000"), 1L, 1L),
            after = preview,
            auditCode = "AUD-1",
        )
        val blueReq = BlueCostAdjustmentRequest(
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
            deltaCostBase = BigDecimal("-100"),
            reasonCode = "REBATE",
            reasonDetail = "降价折让",
        )
        `when`(adjustmentService.applyBlueAdjustment(blueReq, null)).thenReturn(execResp)

        mockMvc.perform(
            post("/api/inventory/cost/adjustments/blue-adjustment")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "warehouseCode":"WH-1",
                      "skuCode":"SKU-1",
                      "adjustmentType":"BLUE_DEDUCTION",
                      "deltaCostBase":-100,
                      "reasonCode":"REBATE",
                      "reasonDetail":"降价折让"
                    }
                    """.trimIndent(),
                ),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.adjustmentCode").value("CADJ-1"))

        `when`(
            projectionRebuilder.rebuild(
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                dryRun = true,
                triggeringAdjustmentCode = null,
                reasonCode = "PROJECTION_REBUILD",
                reasonDetail = "未关账期 CQRS 投影重放",
                operatorIdOverride = null,
            ),
        ).thenReturn(
            ProjectionRebuildResponse(
                dryRun = true,
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                checkpointPeriodKey = null,
                checkpointLedgerSeq = 0L,
                replayedLedgerCount = 2,
                previousEpoch = 1L,
                newEpoch = 2L,
                cogsDeltaBase = BigDecimal("-800.0000"),
                before = preview,
                after = preview,
            ),
        )
        mockMvc.perform(
            post("/api/inventory/cost/projections/rebuild")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"warehouseCode":"WH-1","skuCode":"SKU-1","dryRun":true}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.newEpoch").value(2))

        val periodResp = CostAccountingPeriodResponse(
            id = 1L,
            periodKey = "2026-12",
            periodStart = LocalDate.of(2026, 12, 1),
            periodEnd = LocalDate.of(2026, 12, 31),
            status = AccountingPeriodStatus.CLOSED,
            closedBy = "fin-1",
            closedAt = LocalDateTime.of(2026, 12, 31, 23, 59),
            snapshotCount = 1,
            totalInventoryValueBase = BigDecimal("900.0000"),
        )
        `when`(periodService.listPeriods()).thenReturn(listOf(periodResp))
        mockMvc.perform(get("/api/inventory/cost/periods"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data[0].periodKey").value("2026-12"))

        `when`(periodService.closePeriod("2026-12")).thenThrow(
            BusinessException(BusinessException.COST_PERIOD_PREVIOUS_OPEN, "更早期间未关账"),
        )
        mockMvc.perform(post("/api/inventory/cost/periods/2026-12/close"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(BusinessException.COST_PERIOD_PREVIOUS_OPEN))

        val log = InventoryCostAuditLog().apply {
            id = 1L
            auditCode = "AUD-1"
            warehouseCode = "WH-1"
            skuCode = "SKU-1"
            actionType = "BLUE_DEDUCTION"
        }
        `when`(auditLogRepository.search("WH-1", "SKU-1", null, PageRequest.of(0, 20)))
            .thenReturn(PageImpl(listOf(log), PageRequest.of(0, 20), 1))
        mockMvc.perform(get("/api/inventory/cost/audits?warehouseCode=WH-1&skuCode=SKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].auditCode").value("AUD-1"))

        `when`(auditService.verifyChain("WH-1", "SKU-1")).thenReturn(
            InventoryCostAuditService.ChainVerificationResult("WH-1", "SKU-1", true, 3),
        )
        mockMvc.perform(get("/api/inventory/cost/audits/verify-chain?warehouseCode=WH-1&skuCode=SKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.valid").value(true))
            .andExpect(jsonPath("$.data.recordCount").value(3))

        val asOfTime = LocalDateTime.of(2026, 12, 10, 12, 0)
        `when`(queryService.getPriceSnapshotAsOf("WH-1", "SKU-1", asOfTime)).thenReturn(
            InventoryCostPriceSnapshotResponse(
                id = 1L,
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                projectionEpoch = 2L,
                snapshotVersion = 1L,
                ledgerSeq = 1L,
                ledgerId = 1L,
                effectiveAt = asOfTime,
                changeType = "PURCHASE_INBOUND",
                qtyBefore = 0,
                qtyAfter = 10,
                totalCostBefore = BigDecimal.ZERO,
                totalCostAfter = BigDecimal("1000.0000"),
                unitCostBefore = BigDecimal.ZERO,
                unitCostAfter = BigDecimal("100.000000"),
                isActive = true,
                supersededByEpoch = null,
                adjustmentCode = null,
                auditCode = "AUD-1",
            ),
        )
        mockMvc.perform(get("/api/inventory/cost/price-snapshots/as-of?warehouseCode=WH-1&skuCode=SKU-1&asOf=2026-12-10T12:00:00"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.projectionEpoch").value(2))

        `when`(queryService.diffPriceSnapshots("WH-1", "SKU-1", 1L, 2L)).thenReturn(
            PriceSnapshotDiffResponse(
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                fromEpoch = 1L,
                toEpoch = 2L,
                fromSnapshots = emptyList(),
                toSnapshots = emptyList(),
                fromFinalUnitCost = BigDecimal("120.000000"),
                toFinalUnitCost = BigDecimal("100.000000"),
                unitCostDiff = BigDecimal("-20.000000"),
                fromFinalTotalCost = BigDecimal("7200.0000"),
                toFinalTotalCost = BigDecimal("6000.0000"),
                totalCostDiff = BigDecimal("-1200.0000"),
            ),
        )
        mockMvc.perform(get("/api/inventory/cost/price-snapshots/diff?warehouseCode=WH-1&skuCode=SKU-1&fromEpoch=1&toEpoch=2"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.unitCostDiff").value(-20.0))

        `when`(queryService.listAdjustments("WH-1", null, null, null, PageRequest.of(0, 20)))
            .thenReturn(PageResponse(emptyList(), 0L, 0, 20))
        mockMvc.perform(get("/api/inventory/cost/adjustments?warehouseCode=WH-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(0))
    }

    @Test
    fun `verify-chain returns ResponseDto 400 when required query params are missing`() {
        mockMvc.perform(get("/api/inventory/cost/audits/verify-chain"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value("缺少必填请求参数: warehouseCode"))

        mockMvc.perform(get("/api/inventory/cost/audits/verify-chain?warehouseCode=WH-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(400))
            .andExpect(jsonPath("$.message").value("缺少必填请求参数: skuCode"))
    }
}
