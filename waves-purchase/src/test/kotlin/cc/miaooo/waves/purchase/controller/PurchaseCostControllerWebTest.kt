package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.purchase.dto.CreatePurchaseCostChargeRequest
import cc.miaooo.waves.purchase.dto.CreatePurchasePriceAdjustmentRequest
import cc.miaooo.waves.purchase.dto.PreviewPurchaseCostChargeRequest
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeAllocationPreviewResponse
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeAllocationResponse
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeResponse
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentItemRequest
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentResponse
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.PurchaseCostChargeService
import cc.miaooo.waves.purchase.service.PurchasePriceAdjustmentService
import org.assertj.core.api.Assertions.assertThat
import org.hamcrest.Matchers
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal

/**
 * 采购成本 HTTP 接口测试（standalone MockMvc）：验证路由、入参校验、参数透传与错误码映射，
 * 不启动 Spring 上下文。
 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseCostControllerWebTest {

    @Mock
    private lateinit var chargeService: PurchaseCostChargeService

    @Mock
    private lateinit var adjustmentService: PurchasePriceAdjustmentService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(PurchaseCostController(chargeService, adjustmentService))
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    // ===============================================================================================
    // 夹具
    // ===============================================================================================

    private val chargeJson = """
        {"chargeCode":"PCC-1","purchaseOrderCode":"PO-1","costItemType":"FREIGHT",
         "allocationMethod":"BY_AMOUNT","amount":100,"counterpartyType":"LOGISTICS","counterpartyCode":"LOG-1"}
    """.trimIndent()

    private val adjustmentJson = """
        {"adjustmentCode":"PPA-1","receiveOrderCode":"RO-1","adjustmentType":"BLUE_DEDUCTION",
         "reasonCode":"SUPPLIER_DISCOUNT","reasonDetail":"事后折让",
         "items":[{"skuCode":"SKU-1","deltaAmount":-21.2,"deltaCostBase":-20}]}
    """.trimIndent()

    private fun dummyChargeRequest() = CreatePurchaseCostChargeRequest(
        chargeCode = "stub",
        purchaseOrderCode = "stub",
        costItemType = "stub",
        allocationMethod = CostAllocationMethod.BY_AMOUNT,
        amount = BigDecimal.ONE,
        counterpartyType = CounterpartyType.SUPPLIER,
        counterpartyCode = "stub",
    )

    private fun dummyPreviewRequest() = PreviewPurchaseCostChargeRequest(
        purchaseOrderCode = "stub",
        allocationMethod = CostAllocationMethod.BY_AMOUNT,
        amount = BigDecimal.ONE,
    )

    private fun dummyAdjustmentRequest() = CreatePurchasePriceAdjustmentRequest(
        adjustmentCode = "stub",
        receiveOrderCode = "stub",
        adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
        reasonCode = "stub",
        reasonDetail = "stub",
        items = listOf(PurchasePriceAdjustmentItemRequest("stub", deltaAmount = BigDecimal.ONE, deltaCostBase = BigDecimal.ONE)),
    )

    /** Kotlin 非空参数下 any() 返回 null，用占位实参兜住类型，运行期仍按匹配器匹配。 */
    private fun anyChargeRequest(): CreatePurchaseCostChargeRequest = any(CreatePurchaseCostChargeRequest::class.java) ?: dummyChargeRequest()

    private fun anyPreviewRequest(): PreviewPurchaseCostChargeRequest = any(PreviewPurchaseCostChargeRequest::class.java) ?: dummyPreviewRequest()

    private fun anyAdjustmentRequest(): CreatePurchasePriceAdjustmentRequest =
        any(CreatePurchasePriceAdjustmentRequest::class.java) ?: dummyAdjustmentRequest()

    /** Kotlin 非空参数下 capture() 返回 null，用占位实参兜住类型，运行期仍由捕获器取值。 */
    private fun <T> capture(captor: ArgumentCaptor<T>, dummy: T): T = captor.capture() ?: dummy

    private fun chargeResponse(status: PurchaseCostChargeStatus) = PurchaseCostChargeResponse(
        id = 1L,
        chargeCode = "PCC-1",
        purchaseOrderCode = "PO-1",
        receiveOrderCode = null,
        costItemType = "FREIGHT",
        allocationMethod = CostAllocationMethod.BY_AMOUNT,
        capitalizable = true,
        currencyCode = "CNY",
        exchangeRate = BigDecimal("1.000000"),
        amount = BigDecimal("100.0000"),
        amountBase = BigDecimal("100.0000"),
        counterpartyType = CounterpartyType.LOGISTICS,
        counterpartyCode = "LOG-1",
        generateSettlement = true,
        status = status,
        reversedChargeCode = null,
        reason = null,
        operatorId = null,
        postedAt = null,
        allocations = listOf(PurchaseCostChargeAllocationResponse("SKU-1", BigDecimal("200.0000"), BigDecimal("100.0000"))),
    )

    private fun adjustmentResponse(status: PurchasePriceAdjustmentStatus) = PurchasePriceAdjustmentResponse(
        id = 1L,
        adjustmentCode = "PPA-1",
        purchaseOrderCode = "PO-1",
        receiveOrderCode = "RO-1",
        warehouseCode = "WH-1",
        adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
        snapshotMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
        adjustSettlement = true,
        currencyCode = "CNY",
        exchangeRate = BigDecimal("1.000000"),
        totalDeltaAmount = BigDecimal("-21.2000"),
        totalDeltaCostBase = BigDecimal("-20.0000"),
        reasonCode = "SUPPLIER_DISCOUNT",
        reasonDetail = "事后折让",
        status = status,
        operatorId = null,
        postedAt = null,
        items = emptyList(),
    )

    // ===============================================================================================
    // 采购附加费用
    // ===============================================================================================

    @Test
    @DisplayName("POST /charges：请求体映射为入参对象并返回费用单 JSON")
    fun shouldCreateCharge() {
        `when`(chargeService.create(anyChargeRequest())).thenReturn(chargeResponse(PurchaseCostChargeStatus.DRAFT))

        mockMvc.perform(post("/api/purchase-cost/charges").contentType(MediaType.APPLICATION_JSON).content(chargeJson))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.chargeCode").value("PCC-1"))
            .andExpect(jsonPath("$.data.status").value("DRAFT"))
            .andExpect(jsonPath("$.data.allocationMethod").value("BY_AMOUNT"))
            .andExpect(jsonPath("$.data.counterpartyType").value("LOGISTICS"))
            .andExpect(jsonPath("$.data.amount").value(100.0000))
            .andExpect(jsonPath("$.data.capitalizable").value(true))
            .andExpect(jsonPath("$.data.allocations[0].skuCode").value("SKU-1"))
            .andExpect(jsonPath("$.data.allocations[0].allocatedAmountBase").value(100.0000))

        val captor = ArgumentCaptor.forClass(CreatePurchaseCostChargeRequest::class.java)
        verify(chargeService).create(capture(captor, dummyChargeRequest()))
        val request = captor.value
        assertThat(request.amount).isEqualByComparingTo("100")
        assertThat(request.capitalizable).isTrue()
        assertThat(request.generateSettlement).isTrue()
        assertThat(request.currencyCode).isEqualTo("CNY")
        assertThat(request.exchangeRate).isNull()
    }

    @Test
    @DisplayName("POST /charges：入参校验失败返回 400 且不触达服务层")
    fun shouldRejectInvalidChargeRequest() {
        val tooLongCode = "X".repeat(65)
        val cases = listOf(
            chargeJson.replace("\"chargeCode\":\"PCC-1\"", "\"chargeCode\":\" \"") to "费用单编码不能为空",
            chargeJson.replace("\"amount\":100", "\"amount\":0") to "费用金额必须大于0",
            chargeJson.replace("\"counterpartyCode\":\"LOG-1\"", "\"counterpartyCode\":\"\"") to "往来方编码不能为空",
            // 编码列宽 64：超长入参在接口层即被拦截，避免 db profile 下的列宽溢出
            chargeJson.replace("\"chargeCode\":\"PCC-1\"", "\"chargeCode\":\"$tooLongCode\"") to "费用单编码长度不能超过64",
        )
        for ((body, expectedMessage) in cases) {
            mockMvc.perform(post("/api/purchase-cost/charges").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(Matchers.containsString(expectedMessage)))
        }
        verify(chargeService, never()).create(anyChargeRequest())
    }

    @Test
    @DisplayName("GET /charges：分页与过滤参数透传服务层")
    fun shouldListChargesWithFilters() {
        `when`(chargeService.list(PageRequest.of(1, 5), "PO-1", PurchaseCostChargeStatus.POSTED))
            .thenReturn(PageResponse(listOf(chargeResponse(PurchaseCostChargeStatus.POSTED)), 11, 1, 5))

        mockMvc.perform(
            get("/api/purchase-cost/charges")
                .param("page", "1").param("size", "5")
                .param("purchaseOrderCode", "PO-1").param("status", "POSTED"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(11))
            .andExpect(jsonPath("$.data.page").value(1))
            .andExpect(jsonPath("$.data.size").value(5))
            .andExpect(jsonPath("$.data.content[0].status").value("POSTED"))
    }

    @Test
    @DisplayName("GET /charges：未传过滤条件时以 null 与默认分页调用服务层")
    fun shouldListChargesWithDefaults() {
        `when`(chargeService.list(PageRequest.of(0, 20), null, null)).thenReturn(PageResponse(emptyList(), 0, 0, 20))

        mockMvc.perform(get("/api/purchase-cost/charges"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(0))
            .andExpect(jsonPath("$.data.content").isEmpty())
    }

    @Test
    @DisplayName("GET /charges/stats 与 /charges/code/{code}：返回统计与明细")
    fun shouldGetChargeStatsAndDetail() {
        `when`(chargeService.stats()).thenReturn(StatusStatsResponse(3, mapOf("POSTED" to 2L, "DRAFT" to 1L)))
        `when`(chargeService.getByCode("PCC-1")).thenReturn(chargeResponse(PurchaseCostChargeStatus.DRAFT))

        mockMvc.perform(get("/api/purchase-cost/charges/stats"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(3))
            .andExpect(jsonPath("$.data.byStatus.POSTED").value(2))
        mockMvc.perform(get("/api/purchase-cost/charges/code/PCC-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.chargeCode").value("PCC-1"))
    }

    @Test
    @DisplayName("POST /charges/preview：透传试算入参并返回分摊明细")
    fun shouldPreviewAllocation() {
        `when`(chargeService.previewAllocation(anyPreviewRequest())).thenReturn(
            PurchaseCostChargeAllocationPreviewResponse(
                purchaseOrderCode = "PO-1",
                receiveOrderCode = null,
                allocationMethod = CostAllocationMethod.BY_AMOUNT,
                currencyCode = "CNY",
                exchangeRate = BigDecimal.ONE,
                amount = BigDecimal.TEN,
                amountBase = BigDecimal.TEN,
                totalWeightBasis = BigDecimal("200.0000"),
                allocations = listOf(PurchaseCostChargeAllocationResponse("SKU-1", BigDecimal("200.0000"), BigDecimal("10.0000"))),
            ),
        )

        mockMvc.perform(
            post("/api/purchase-cost/charges/preview").contentType(MediaType.APPLICATION_JSON)
                .content("""{"purchaseOrderCode":"PO-1","allocationMethod":"BY_AMOUNT","amount":10}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.amountBase").value(10))
            .andExpect(jsonPath("$.data.totalWeightBasis").value(200.0000))
            .andExpect(jsonPath("$.data.allocations[0].allocatedAmountBase").value(10.0000))

        val captor = ArgumentCaptor.forClass(PreviewPurchaseCostChargeRequest::class.java)
        verify(chargeService).previewAllocation(capture(captor, dummyPreviewRequest()))
        assertThat(captor.value.allocationMethod).isEqualTo(CostAllocationMethod.BY_AMOUNT)
        assertThat(captor.value.receiveOrderCode).isNull()
        assertThat(captor.value.currencyCode).isEqualTo("CNY")
    }

    @Test
    @DisplayName("POST /charges/code/{code}/post：过账并返回最新费用单")
    fun shouldPostCharge() {
        `when`(chargeService.post("PCC-1")).thenReturn(chargeResponse(PurchaseCostChargeStatus.POSTED))

        mockMvc.perform(post("/api/purchase-cost/charges/code/PCC-1/post"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.status").value("POSTED"))
    }

    @Test
    @DisplayName("POST /charges/code/{code}/reverse：红冲原因来自请求体，缺省请求体时以空原因交服务层判定")
    fun shouldReverseCharge() {
        `when`(chargeService.reverse("PCC-1", "运费录错")).thenReturn(chargeResponse(PurchaseCostChargeStatus.REVERSED))
        `when`(chargeService.reverse("PCC-2", ""))
            .thenThrow(BusinessException(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID, "红冲原因不能为空"))

        mockMvc.perform(
            post("/api/purchase-cost/charges/code/PCC-1/reverse")
                .contentType(MediaType.APPLICATION_JSON).content("""{"reason":"运费录错"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.status").value("REVERSED"))
        mockMvc.perform(post("/api/purchase-cost/charges/code/PCC-2/reverse"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID))
            .andExpect(jsonPath("$.message").value("红冲原因不能为空"))
            .andExpect(jsonPath("$.data").doesNotExist())
    }

    // ===============================================================================================
    // 采购事后价差调账
    // ===============================================================================================

    @Test
    @DisplayName("POST /adjustments：请求体映射为入参对象并返回调账单 JSON")
    fun shouldCreateAdjustment() {
        `when`(adjustmentService.create(anyAdjustmentRequest())).thenReturn(adjustmentResponse(PurchasePriceAdjustmentStatus.DRAFT))

        mockMvc.perform(post("/api/purchase-cost/adjustments").contentType(MediaType.APPLICATION_JSON).content(adjustmentJson))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.adjustmentCode").value("PPA-1"))
            .andExpect(jsonPath("$.data.adjustmentType").value("BLUE_DEDUCTION"))
            .andExpect(jsonPath("$.data.snapshotMode").value("PROSPECTIVE_CURRENT"))
            .andExpect(jsonPath("$.data.totalDeltaAmount").value(-21.2))
            .andExpect(jsonPath("$.data.status").value("DRAFT"))

        val captor = ArgumentCaptor.forClass(CreatePurchasePriceAdjustmentRequest::class.java)
        verify(adjustmentService).create(capture(captor, dummyAdjustmentRequest()))
        val request = captor.value
        assertThat(request.items.single().skuCode).isEqualTo("SKU-1")
        assertThat(request.items.single().adjustQty).isEqualTo(0)
        assertThat(request.items.single().deltaCostBase).isEqualByComparingTo("-20")
        assertThat(request.adjustSettlement).isTrue()
        assertThat(request.snapshotMode).isEqualTo(CostAdjustmentMode.PROSPECTIVE_CURRENT)
    }

    @Test
    @DisplayName("POST /adjustments：入参校验失败返回 400 且不触达服务层")
    fun shouldRejectInvalidAdjustmentRequest() {
        val tooLongDetail = "x".repeat(501)
        val cases = listOf(
            adjustmentJson.replace("\"reasonDetail\":\"事后折让\"", "\"reasonDetail\":\" \"") to "原因说明不能为空",
            adjustmentJson.replace("\"reasonCode\":\"SUPPLIER_DISCOUNT\"", "\"reasonCode\":\"\"") to "原因码不能为空",
            adjustmentJson.replace("\"skuCode\":\"SKU-1\"", "\"skuCode\":\" \"") to "SKU编码不能为空",
            adjustmentJson.replace("\"reasonDetail\":\"事后折让\"", "\"reasonDetail\":\"$tooLongDetail\"") to "原因说明长度不能超过500",
        )
        for ((body, expectedMessage) in cases) {
            mockMvc.perform(post("/api/purchase-cost/adjustments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(Matchers.containsString(expectedMessage)))
        }
        verify(adjustmentService, never()).create(anyAdjustmentRequest())
    }

    @Test
    @DisplayName("GET /adjustments：三个过滤条件与分页参数透传服务层")
    fun shouldListAdjustmentsWithFilters() {
        `when`(adjustmentService.list(PageRequest.of(2, 5), "PO-1", "RO-1", PurchasePriceAdjustmentStatus.POSTED))
            .thenReturn(PageResponse(listOf(adjustmentResponse(PurchasePriceAdjustmentStatus.POSTED)), 6, 2, 5))

        mockMvc.perform(
            get("/api/purchase-cost/adjustments")
                .param("page", "2").param("size", "5")
                .param("purchaseOrderCode", "PO-1").param("receiveOrderCode", "RO-1").param("status", "POSTED"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(6))
            .andExpect(jsonPath("$.data.content[0].status").value("POSTED"))
    }

    @Test
    @DisplayName("GET /adjustments/stats、/adjustments/code/{code} 与 post / cancel：委托服务层")
    fun shouldGetAdjustmentStatsDetailPostAndCancel() {
        `when`(adjustmentService.stats()).thenReturn(StatusStatsResponse(1, mapOf("DRAFT" to 1L)))
        `when`(adjustmentService.getByCode("PPA-1")).thenReturn(adjustmentResponse(PurchasePriceAdjustmentStatus.DRAFT))
        `when`(adjustmentService.post("PPA-1")).thenReturn(adjustmentResponse(PurchasePriceAdjustmentStatus.POSTED))
        `when`(adjustmentService.cancel("PPA-1")).thenReturn(adjustmentResponse(PurchasePriceAdjustmentStatus.CANCELLED))

        mockMvc.perform(get("/api/purchase-cost/adjustments/stats"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.byStatus.DRAFT").value(1))
        mockMvc.perform(get("/api/purchase-cost/adjustments/code/PPA-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.warehouseCode").value("WH-1"))
        mockMvc.perform(post("/api/purchase-cost/adjustments/code/PPA-1/post"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.status").value("POSTED"))
        mockMvc.perform(post("/api/purchase-cost/adjustments/code/PPA-1/cancel"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.status").value("CANCELLED"))
    }

    @Test
    @DisplayName("业务异常统一映射为 HTTP 200 + 业务错误码：费用单不存在 4015、编码重复 4016、状态非法 4017")
    fun shouldMapChargeBusinessErrorCodes() {
        `when`(chargeService.getByCode("X")).thenThrow(BusinessException(BusinessException.PURCHASE_COST_CHARGE_NOT_FOUND, "费用单不存在"))
        `when`(chargeService.create(anyChargeRequest()))
            .thenThrow(BusinessException(BusinessException.PURCHASE_COST_CHARGE_DUPLICATE, "编码已存在"))
        `when`(chargeService.post("X"))
            .thenThrow(BusinessException(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID, "状态不允许"))

        mockMvc.perform(get("/api/purchase-cost/charges/code/X"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(4015))
            .andExpect(jsonPath("$.data").doesNotExist())
        mockMvc.perform(post("/api/purchase-cost/charges").contentType(MediaType.APPLICATION_JSON).content(chargeJson))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(4016))
            .andExpect(jsonPath("$.message").value("编码已存在"))
        mockMvc.perform(post("/api/purchase-cost/charges/code/X/post"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(4017))
    }

    @Test
    @DisplayName("业务异常统一映射为 HTTP 200 + 业务错误码：调账单不存在 4018、编码重复 4019、状态非法 4017")
    fun shouldMapAdjustmentBusinessErrorCodes() {
        `when`(adjustmentService.getByCode("X"))
            .thenThrow(BusinessException(BusinessException.PURCHASE_PRICE_ADJUSTMENT_NOT_FOUND, "调账单不存在"))
        `when`(adjustmentService.create(anyAdjustmentRequest()))
            .thenThrow(BusinessException(BusinessException.PURCHASE_PRICE_ADJUSTMENT_DUPLICATE, "编码已存在"))
        `when`(adjustmentService.post("X"))
            .thenThrow(BusinessException(BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID, "状态不允许"))

        mockMvc.perform(get("/api/purchase-cost/adjustments/code/X"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(4018))
        mockMvc.perform(post("/api/purchase-cost/adjustments").contentType(MediaType.APPLICATION_JSON).content(adjustmentJson))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(4019))
        mockMvc.perform(post("/api/purchase-cost/adjustments/code/X/post"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(4017))
    }

    @Test
    @DisplayName("全部 13 个接口均显式声明了对应的成本权限")
    fun shouldDeclareCostPermissionsOnEveryEndpoint() {
        val requiredByEndpoint = PurchaseCostController::class.java.declaredMethods
            .filterNot { it.isSynthetic }
            .associate { method -> method.name to method.getAnnotation(RequirePermission::class.java)?.value?.toList() }

        // 任一接口漏标注解时对应值为 null，下面两条断言直接失败
        assertThat(requiredByEndpoint.keys).containsExactlyInAnyOrder(
            "listCharges", "chargeStats", "getCharge", "previewAllocation", "createCharge", "postCharge", "reverseCharge",
            "listAdjustments", "adjustmentStats", "getAdjustment", "createAdjustment", "postAdjustment", "cancelAdjustment",
        )
        assertThat(requiredByEndpoint.values).doesNotContainNull()
        assertThat(requiredByEndpoint.filterValues { it == listOf(PurchasePermission.COST_READ) }.keys)
            .containsExactlyInAnyOrder(
                "listCharges", "chargeStats", "getCharge", "previewAllocation",
                "listAdjustments", "adjustmentStats", "getAdjustment",
            )
        assertThat(requiredByEndpoint.filterValues { it == listOf(PurchasePermission.COST_WRITE) }.keys)
            .containsExactlyInAnyOrder("createCharge", "createAdjustment", "cancelAdjustment")
        assertThat(requiredByEndpoint.filterValues { it == listOf(PurchasePermission.COST_ADJUST) }.keys)
            .containsExactlyInAnyOrder("postCharge", "reverseCharge", "postAdjustment")

        assertThat(PurchasePermission.COST_READ.code).isEqualTo("purchase:cost:read")
        assertThat(PurchasePermission.COST_WRITE.code).isEqualTo("purchase:cost:write")
        assertThat(PurchasePermission.COST_ADJUST.code).isEqualTo("purchase:cost:adjust")
        assertThat(PurchasePermission.entries.map { it.code }).doesNotHaveDuplicates()
    }
}
