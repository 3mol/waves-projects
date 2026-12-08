package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.ordersync.report.dto.InventoryReportRecordResponse
import cc.miaooo.waves.ordersync.report.dto.InventoryReportStateResponse
import cc.miaooo.waves.ordersync.report.dto.MockPlatformStockResponse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.LocalDateTime

@ExtendWith(MockitoExtension::class)
class InventoryReportControllerTest {

    @Mock
    private lateinit var inventoryReportService: InventoryReportService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(InventoryReportController(inventoryReportService))
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    @Test
    fun `states, records, and mock-platform-stock endpoints forward filters and return ResponseDto`() {
        val now = LocalDateTime.of(2026, 12, 8, 12, 0)
        val pageable = PageRequest.of(0, 20)

        Mockito.`when`(inventoryReportService.listStates("SHOP-A", "PSKU-1", SalesPlatform.AMAZON, pageable))
            .thenReturn(
                PageResponse(
                    content = listOf(
                        InventoryReportStateResponse(
                            id = 1L,
                            shopCode = "SHOP-A",
                            platformSku = "PSKU-1",
                            salesPlatform = SalesPlatform.AMAZON,
                            skuCode = "SKU-1",
                            lastAppliedVersion = 3L,
                            lastReportedQty = 40,
                            lastStatus = InventoryReportStatus.SUCCESS,
                            lastExternalRequestId = "MOCK-REP-1",
                            lastError = null,
                            lastReportedAt = now,
                            updatedAt = now,
                        ),
                    ),
                    total = 1L,
                    page = 0,
                    size = 20,
                ),
            )

        mockMvc.perform(get("/api/sync/inventory-reports/states?shopCode=SHOP-A&platformSku=PSKU-1&salesPlatform=AMAZON"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content[0].lastAppliedVersion").value(3))
            .andExpect(jsonPath("$.data.content[0].lastReportedQty").value(40))

        Mockito.`when`(inventoryReportService.listRecords("SHOP-A", "PSKU-1", InventoryReportStatus.SUCCESS, pageable))
            .thenReturn(
                PageResponse(
                    content = listOf(
                        InventoryReportRecordResponse(
                            id = 10L,
                            reportRequestId = "req-1",
                            shopCode = "SHOP-A",
                            platformSku = "PSKU-1",
                            skuCode = "SKU-1",
                            salesPlatform = SalesPlatform.AMAZON,
                            sellableQty = 40,
                            reportVersion = 3L,
                            forceReport = false,
                            status = InventoryReportStatus.SUCCESS,
                            adapterName = "MockInventoryReporter",
                            externalRequestId = "MOCK-REP-1",
                            responseMessage = "ok",
                            createdAt = now,
                        ),
                    ),
                    total = 1L,
                    page = 0,
                    size = 20,
                ),
            )

        mockMvc.perform(get("/api/sync/inventory-reports/records?shopCode=SHOP-A&platformSku=PSKU-1&status=SUCCESS"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content[0].reportRequestId").value("req-1"))

        Mockito.`when`(inventoryReportService.listMockPlatformStocks("SHOP-A", "PSKU-1"))
            .thenReturn(
                listOf(
                    MockPlatformStockResponse(
                        shopCode = "SHOP-A",
                        platformSku = "PSKU-1",
                        skuCode = "SKU-1",
                        salesPlatform = SalesPlatform.AMAZON,
                        sellableQty = 40,
                        reportVersion = 3L,
                        externalRequestId = "MOCK-REP-1",
                        updatedAt = now,
                    ),
                ),
            )

        mockMvc.perform(get("/api/sync/inventory-reports/mock-platform-stock?shopCode=SHOP-A&platformSku=PSKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data[0].sellableQty").value(40))
    }
}
