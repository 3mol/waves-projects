package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.inventory.dto.CostVarianceEntryResponse
import cc.miaooo.waves.inventory.dto.InventoryCostLedgerResponse
import cc.miaooo.waves.inventory.dto.InventoryCostPriceSnapshotResponse
import cc.miaooo.waves.inventory.dto.InventoryCostSnapshotResponse
import cc.miaooo.waves.inventory.dto.TransferInTransitCostResponse
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.service.InventoryCostQueryService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal
import java.time.LocalDateTime

@ExtendWith(MockitoExtension::class)
class InventoryCostQueryControllerTest {

    @Mock private lateinit var queryService: InventoryCostQueryService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(InventoryCostQueryController(queryService))
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    @Test
    fun `all six GET endpoints return expected envelopes and 5044 propagates cleanly`() {
        val now = LocalDateTime.of(2026, 12, 19, 10, 0)
        val pageable = PageRequest.of(0, 20)

        val snap = InventoryCostSnapshotResponse(
            id = 1L,
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            onHandQty = 10,
            totalCostBase = BigDecimal("1000.0000"),
            movingAvgUnitCost = BigDecimal("100.000000"),
            lastLedgerSeq = 2L,
            snapshotVersion = 2L,
            projectionEpoch = 1L,
            lastCostChangeAt = now,
        )
        `when`(queryService.listSnapshots("WH-1", "SKU-1", pageable)).thenReturn(
            PageResponse(listOf(snap), 1L, 0, 20),
        )
        mockMvc.perform(get("/api/inventory/cost/snapshots?warehouseCode=WH-1&skuCode=SKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content[0].movingAvgUnitCost").value(100.0))

        `when`(queryService.getSnapshot("WH-1", "SKU-1")).thenReturn(snap)
        mockMvc.perform(get("/api/inventory/cost/snapshots/WH-1/SKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.skuCode").value("SKU-1"))

        `when`(queryService.getSnapshot("WH-1", "MISSING")).thenThrow(
            BusinessException(BusinessException.COST_SNAPSHOT_NOT_FOUND, "存货成本快照不存在"),
        )
        mockMvc.perform(get("/api/inventory/cost/snapshots/WH-1/MISSING"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(BusinessException.COST_SNAPSHOT_NOT_FOUND))

        val ledger = InventoryCostLedgerResponse(
            id = 1L,
            ledgerCode = "CL-1",
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            ledgerSeq = 1L,
            periodKey = "2026-12",
            idempotencyKey = "IDEM-1",
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-1",
            reversalOfLedgerId = null,
            effectiveTargetSeq = null,
            batchAdjustCode = null,
            qtyDelta = 10,
            costDeltaBase = BigDecimal("1000.0000"),
            unitCostApplied = BigDecimal("100.000000"),
            currencyCode = "CNY",
            exchangeRate = BigDecimal("1.000000"),
            originalAmount = BigDecimal("1000.0000"),
            occurredAt = now,
            createdBy = "SYSTEM",
        )
        `when`(queryService.listLedgers("WH-1", "SKU-1", "2026-12", "IB-1", pageable)).thenReturn(
            PageResponse(listOf(ledger), 1L, 0, 20),
        )
        mockMvc.perform(get("/api/inventory/cost/ledgers?warehouseCode=WH-1&skuCode=SKU-1&periodKey=2026-12&sourceDocCode=IB-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].ledgerCode").value("CL-1"))

        val variance = CostVarianceEntryResponse(
            id = 1L,
            varianceCode = "CV-1",
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            periodKey = "2026-12",
            varianceType = CostVarianceType.MISSING_COST_BASIS,
            amountBase = BigDecimal.ZERO,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-1",
            ledgerId = 1L,
            adjustmentCode = null,
            remark = null,
            createdAt = now,
        )
        `when`(queryService.listVariances("WH-1", "SKU-1", "2026-12", CostVarianceType.MISSING_COST_BASIS, pageable)).thenReturn(
            PageResponse(listOf(variance), 1L, 0, 20),
        )
        mockMvc.perform(get("/api/inventory/cost/variances?warehouseCode=WH-1&skuCode=SKU-1&periodKey=2026-12&varianceType=MISSING_COST_BASIS"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].varianceCode").value("CV-1"))

        val transit = TransferInTransitCostResponse(
            id = 1L,
            shipmentCode = "MPS-1",
            transferOrderCode = "TO-1",
            fromWarehouseCode = "WH-1",
            toWarehouseCode = "WH-2",
            skuCode = "SKU-1",
            quantity = 5,
            goodsCostBase = BigDecimal("500.0000"),
            allocatedFreightBase = BigDecimal("25.0000"),
            status = TransferTransitCostStatus.CAPITALIZED,
            outboundOrderCode = "OB-1",
            inboundOrderCode = "IB-1",
            capitalizedAt = now,
        )
        `when`(queryService.listInTransit("MPS-1", "TO-1", "WH-2", TransferTransitCostStatus.CAPITALIZED, pageable)).thenReturn(
            PageResponse(listOf(transit), 1L, 0, 20),
        )
        mockMvc.perform(get("/api/inventory/cost/in-transit?shipmentCode=MPS-1&transferOrderCode=TO-1&toWarehouseCode=WH-2&status=CAPITALIZED"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].shipmentCode").value("MPS-1"))

        val priceSnap = InventoryCostPriceSnapshotResponse(
            id = 1L,
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            projectionEpoch = 1L,
            snapshotVersion = 1L,
            ledgerSeq = 1L,
            ledgerId = 1L,
            effectiveAt = now,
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
        )
        `when`(queryService.listPriceSnapshots("WH-1", "SKU-1", 1L, true, pageable)).thenReturn(
            PageResponse(listOf(priceSnap), 1L, 0, 20),
        )
        mockMvc.perform(get("/api/inventory/cost/price-snapshots?warehouseCode=WH-1&skuCode=SKU-1&projectionEpoch=1&activeOnly=true"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].auditCode").value("AUD-1"))
    }
}
