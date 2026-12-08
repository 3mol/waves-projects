package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.inventory.dto.CentralInventoryResponse
import cc.miaooo.waves.inventory.dto.ChannelReconcileRequest
import cc.miaooo.waves.inventory.dto.ChannelReconcileResponse
import cc.miaooo.waves.inventory.dto.CrossPoolOverlapWarning
import cc.miaooo.waves.inventory.dto.LogicalInventoryFlowResponse
import cc.miaooo.waves.inventory.dto.LogicalInventoryResponse
import cc.miaooo.waves.inventory.dto.SellableInventoryQueryResponse
import cc.miaooo.waves.inventory.dto.SellableInventorySnapshotResponse
import cc.miaooo.waves.inventory.dto.ShopSkuInventoryRuleResponse
import cc.miaooo.waves.inventory.dto.UpsertShopSkuInventoryRuleRequest
import cc.miaooo.waves.inventory.dto.WarehouseStockBreakdown
import cc.miaooo.waves.inventory.service.CentralInventoryService
import cc.miaooo.waves.inventory.service.ChannelInventoryQueryService
import cc.miaooo.waves.inventory.service.ChannelInventoryRecalcWorker
import cc.miaooo.waves.inventory.service.ShopSkuInventoryRuleService
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.LocalDateTime

@ExtendWith(MockitoExtension::class)
class ChannelInventoryControllerTest {

    @Mock private lateinit var skuRuleService: ShopSkuInventoryRuleService
    @Mock private lateinit var centralInventoryService: CentralInventoryService
    @Mock private lateinit var channelInventoryQueryService: ChannelInventoryQueryService
    @Mock private lateinit var channelInventoryRecalcWorker: ChannelInventoryRecalcWorker

    private lateinit var mockMvc: MockMvc
    private val objectMapper = ObjectMapper()

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
            ShopSkuInventoryRuleController(skuRuleService),
            ChannelInventoryController(
                centralInventoryService,
                channelInventoryQueryService,
                channelInventoryRecalcWorker,
            ),
        )
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    @Test
    fun `shop sku rule endpoints list, upsert, delete and propagate business error`() {
        val resp = ShopSkuInventoryRuleResponse(
            id = 1L,
            shopCode = "SHOP-A",
            skuCode = "SKU-1",
            modeOverride = LogicalStockMode.EXCLUSIVE,
            exclusiveQuota = 50,
            exclusivePriority = 10,
            shareRatioOverride = null,
            safetyStockOverride = 2,
            reportEnabledOverride = true,
            createdAt = null,
            updatedAt = null,
        )
        Mockito.`when`(skuRuleService.list("SHOP-A", "SKU-1")).thenReturn(listOf(resp))

        mockMvc.perform(get("/api/inventory/shop-sku-rules?shopCode=SHOP-A&skuCode=SKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data[0].shopCode").value("SHOP-A"))
            .andExpect(jsonPath("$.data[0].exclusiveQuota").value(50))

        val req = UpsertShopSkuInventoryRuleRequest(
            modeOverride = LogicalStockMode.EXCLUSIVE,
            exclusiveQuota = 50,
            exclusivePriority = 10,
            shareRatioOverride = null,
            safetyStockOverride = 2,
            reportEnabledOverride = true,
        )
        Mockito.`when`(skuRuleService.upsert("SHOP-A", "SKU-1", req)).thenReturn(resp)

        mockMvc.perform(
            put("/api/inventory/shop-sku-rules/SHOP-A/SKU-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.skuCode").value("SKU-1"))

        mockMvc.perform(delete("/api/inventory/shop-sku-rules/SHOP-A/SKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
        Mockito.verify(skuRuleService).delete("SHOP-A", "SKU-1")

        Mockito.`when`(skuRuleService.delete("SHOP-A", "MISSING"))
            .thenThrow(BusinessException(BusinessException.SHOP_SKU_RULE_NOT_FOUND, "not found"))
        mockMvc.perform(delete("/api/inventory/shop-sku-rules/SHOP-A/MISSING"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(BusinessException.SHOP_SKU_RULE_NOT_FOUND))
    }

    @Test
    fun `channel central, logical, flow, overlap, sellable and reconcile endpoints work cleanly`() {
        val pageable = PageRequest.of(0, 20)
        val centralPage = PageResponse(
            content = listOf(
                CentralInventoryResponse(
                    skuCode = "SKU-1",
                    scopeKey = "REGION:NA",
                    centralAvailableQty = 100,
                    totalLockedQty = 5,
                    totalInTransitQty = 2,
                    totalUnavailableQty = 1,
                    warehouses = listOf(
                        WarehouseStockBreakdown("WH-US-1", "美西仓", "NA", 100, 5, 2, 1),
                    ),
                ),
            ),
            total = 1L,
            page = 0,
            size = 20,
        )
        Mockito.`when`(
            centralInventoryService.queryCentralInventory(
                skuCode = "SKU-1",
                warehouseRegions = listOf("NA"),
                warehouseCodes = emptyList(),
                pageable = pageable,
            ),
        ).thenReturn(centralPage)

        mockMvc.perform(get("/api/inventory/channel/central?skuCode=SKU-1&warehouseRegions=NA"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content[0].centralAvailableQty").value(100))

        val logicalPage = PageResponse(
            content = listOf(
                LogicalInventoryResponse(
                    id = 1L,
                    shopCode = "SHOP-A",
                    skuCode = "SKU-1",
                    scopeKey = "GLOBAL",
                    logicalMode = LogicalStockMode.SHARED_POOL,
                    centralQty = 100,
                    allocatedQty = 60,
                    ratioNormalized = false,
                    calcVersion = 1L,
                    updatedAt = null,
                ),
            ),
            total = 1L,
            page = 0,
            size = 20,
        )
        Mockito.`when`(channelInventoryQueryService.listLogicalInventory("SHOP-A", "SKU-1", "GLOBAL", pageable))
            .thenReturn(logicalPage)

        mockMvc.perform(get("/api/inventory/channel/logical?shopCode=SHOP-A&skuCode=SKU-1&scopeKey=GLOBAL"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content[0].allocatedQty").value(60))

        val flowPage = PageResponse(
            content = listOf(
                LogicalInventoryFlowResponse(
                    id = 10L,
                    shopCode = "SHOP-A",
                    skuCode = "SKU-1",
                    scopeKey = "GLOBAL",
                    logicalMode = LogicalStockMode.SHARED_POOL,
                    qtyBefore = 0,
                    qtyAfter = 60,
                    delta = 60,
                    centralQty = 100,
                    triggerReason = ChannelRecalcTriggerReason.INVENTORY_CHANGED,
                    referenceCode = "IB-1",
                    createdAt = null,
                ),
            ),
            total = 1L,
            page = 0,
            size = 20,
        )
        Mockito.`when`(channelInventoryQueryService.listLogicalFlows("SHOP-A", "SKU-1", pageable))
            .thenReturn(flowPage)

        mockMvc.perform(get("/api/inventory/channel/logical/flows?shopCode=SHOP-A&skuCode=SKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content[0].delta").value(60))

        Mockito.`when`(channelInventoryQueryService.listCrossPoolOverlaps()).thenReturn(
            listOf(
                CrossPoolOverlapWarning(
                    scopeKeyA = "GLOBAL",
                    shopCodesA = listOf("SHOP-B"),
                    scopeKeyB = "REGION:NA",
                    shopCodesB = listOf("SHOP-A"),
                    overlappingWarehouseCodes = listOf("WH-US-1"),
                ),
            ),
        )

        mockMvc.perform(get("/api/inventory/channel/overlaps"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data[0].overlappingWarehouseCodes[0]").value("WH-US-1"))

        val now = LocalDateTime.of(2026, 12, 7, 12, 0)
        val sellableResp = SellableInventoryQueryResponse(
            snapshots = PageResponse(
                content = listOf(
                    SellableInventorySnapshotResponse(
                        id = 1L,
                        shopCode = "SHOP-A",
                        platformSku = "PSKU-1",
                        skuCode = "SKU-1",
                        salesPlatform = SalesPlatform.AMAZON,
                        sellableSource = SellableStockSource.LOGICAL,
                        scopeKey = "GLOBAL",
                        baseQty = 60,
                        safetyStock = 5,
                        sellableQty = 55,
                        lastDispatchedQty = 55,
                        reportVersion = 2L,
                        lastCalculatedAt = now,
                        lastDispatchedAt = now,
                        updatedAt = now,
                    ),
                ),
                total = 1L,
                page = 0,
                size = 20,
            ),
            crossPoolWarnings = emptyList(),
        )
        Mockito.`when`(channelInventoryQueryService.querySellableSnapshots("SHOP-A", "SKU-1", "PSKU-1", pageable))
            .thenReturn(sellableResp)

        mockMvc.perform(get("/api/inventory/channel/sellable?shopCode=SHOP-A&skuCode=SKU-1&platformSku=PSKU-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.snapshots.content[0].sellableQty").value(55))
            .andExpect(jsonPath("$.data.snapshots.content[0].reportVersion").value(2))

        val reconcileReq = ChannelReconcileRequest(skuCode = "SKU-1", forceReport = true)
        Mockito.`when`(channelInventoryRecalcWorker.reconcile(reconcileReq)).thenReturn(
            ChannelReconcileResponse(
                triggeredSkus = 1,
                recalculatedSkus = 1,
                dispatchedReports = 2,
                skippedReports = 0,
                failedSkus = emptyList(),
            ),
        )

        mockMvc.perform(
            post("/api/inventory/channel/reconcile")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(reconcileReq)),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.dispatchedReports").value(2))

        Mockito.`when`(channelInventoryRecalcWorker.reconcile(ChannelReconcileRequest()))
            .thenThrow(BusinessException(BusinessException.CHANNEL_RECONCILE_IN_PROGRESS, "busy"))
        mockMvc.perform(post("/api/inventory/channel/reconcile"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(BusinessException.CHANNEL_RECONCILE_IN_PROGRESS))
    }
}
