package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.purchase.dto.CreateReceiveOrderRequest
import cc.miaooo.waves.purchase.dto.ReceiveOrderItemRequest
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

/** 收货确认的到仓成本固化：成本继承、尾差吸收、跨采购单汇聚与入库 / 结算口径透传。 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class ReceiveOrderCostTest {

    @Mock
    private lateinit var goodsFeignClient: GoodsFeignClient

    @Mock
    private lateinit var inventoryFeignClient: InventoryFeignClient

    private lateinit var fixture: PurchaseCostFixture

    @BeforeEach
    fun setUp() {
        fixture = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient)
    }

    private fun stubInboundOk(roCode: String) {
        Mockito.`when`(inventoryFeignClient.createInboundOrder(anyInboundRequest()))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        Mockito.`when`(inventoryFeignClient.confirmInboundOrder("IB-$roCode"))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
    }

    private fun anyInboundRequest(): CreateInboundOrderRequest =
        ArgumentMatchers.any(CreateInboundOrderRequest::class.java) ?: dummyRequest()

    private fun dummyRequest() = CreateInboundOrderRequest(
        inboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "PURCHASE_RECEIVE", sourceCode = "stub", items = emptyList(),
    )

    private fun createRo(roCode: String, vararg lines: Triple<String, String, Int>) {
        Mockito.`when`(inventoryFeignClient.getWarehouseByCode("WH-1"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-1")))
        fixture.receiveOrderService.create(
            CreateReceiveOrderRequest(
                receiveOrderCode = roCode,
                supplierCode = "SUP-1",
                warehouseCode = "WH-1",
                items = lines.map { ReceiveOrderItemRequest(it.first, it.second, it.third) },
            ),
        )
    }

    /** 捕获全部入库单创建请求（共 [count] 次）。 */
    private fun capturedInboundRequests(count: Int = 1): List<CreateInboundOrderRequest> {
        val captor = ArgumentCaptor.forClass(CreateInboundOrderRequest::class.java)
        verify(inventoryFeignClient, times(count)).createInboundOrder(captor.capture() ?: dummyRequest())
        return captor.allValues
    }

    @Test
    @DisplayName("confirm：按采购单行当前成本固化到收货行，并按 SKU 透传到仓成本到入库单")
    fun shouldFixLandedCostAndPassThroughToInboundOrder() {
        fixture.createPo()
        stubInboundOk("RO-1")
        createRo("RO-1", Triple("PO-1", "SKU-1", 4), Triple("PO-1", "SKU-2", 5))

        fixture.receiveOrderService.confirm("RO-1")

        val roLines = fixture.receiveOrderRepository.findByCode("RO-1")!!.items
        assertThat(roLines.map { it.unitGoodsCostBase }).containsExactly(BigDecimal("20.000000"), BigDecimal("40.000000"))
        assertThat(roLines.map { it.unitExtraCostBase }).containsOnly(BigDecimal("0.000000"))
        assertThat(roLines.map { it.unitLandedCostBase }).containsExactly(BigDecimal("20.000000"), BigDecimal("40.000000"))
        assertThat(roLines.map { it.totalCostBase }).containsExactly(BigDecimal("80.0000"), BigDecimal("200.0000"))
        assertThat(roLines.map { it.currencyCode }).containsOnly("CNY")
        assertThat(roLines.map { it.exchangeRate }).containsOnly(BigDecimal("1.000000"))

        val inbound = capturedInboundRequests().single()
        assertThat(inbound.inboundOrderCode).isEqualTo("IB-RO-1")
        assertThat(inbound.warehouseCode).isEqualTo("WH-1")
        assertThat(inbound.items.map { it.skuCode }).containsExactly("SKU-1", "SKU-2")
        assertThat(inbound.items.map { it.quantity }).containsExactly(4, 5)
        assertThat(inbound.items.map { it.unitCostBase }).containsExactly(BigDecimal("20.000000"), BigDecimal("40.000000"))
        assertThat(inbound.items.map { it.totalCostBase }).containsExactly(BigDecimal("80.0000"), BigDecimal("200.0000"))
        assertThat(inbound.items.map { it.currencyCode }).containsOnly("CNY")
        assertThat(inbound.items.map { it.exchangeRate }).containsOnly(BigDecimal("1.000000"))
    }

    @Test
    @DisplayName("confirm：分批收货时最后一笔吞掉此前各行舍入产生的尾差，使整行收满后合计精确等于采购单行到仓总成本")
    fun shouldAbsorbRoundingRemainderOnFinalReceipt() {
        // 1.0000 × 1.123456 = 1.123456，逐笔 × 1 件入账 1.1235；整行 3 件到仓总额 3.3704
        fixture.createPo(items = listOf(Triple("SKU-1", 3, "1.0000")), currencyCode = "USD", exchangeRate = BigDecimal("1.123456"))
        stubInboundOk("RO-A")
        createRo("RO-A", Triple("PO-1", "SKU-1", 1))
        fixture.receiveOrderService.confirm("RO-A")
        stubInboundOk("RO-B")
        createRo("RO-B", Triple("PO-1", "SKU-1", 1))
        fixture.receiveOrderService.confirm("RO-B")
        stubInboundOk("RO-C")
        createRo("RO-C", Triple("PO-1", "SKU-1", 1))
        fixture.receiveOrderService.confirm("RO-C")

        val totals = listOf("RO-A", "RO-B", "RO-C").map { roCode ->
            fixture.receiveOrderRepository.findByCode(roCode)!!.items.single().totalCostBase
        }
        assertThat(totals).containsExactly(BigDecimal("1.1235"), BigDecimal("1.1235"), BigDecimal("1.1234"))
        assertThat(totals.sumOf { it }).isEqualByComparingTo("3.3704")
        // 最后一笔的入库成本同样是吸收尾差后的金额
        val lastInbound = capturedInboundRequests(count = 3).last()
        assertThat(lastInbound.items.single().totalCostBase).isEqualByComparingTo("1.1234")
        assertThat(lastInbound.items.single().unitCostBase).isEqualByComparingTo("1.123400")
    }

    @Test
    @DisplayName("confirm：收货前已过账的采购单级附加费由各笔收货按比例继承，整单收满后合计等于附加费全额")
    fun shouldInheritPostedExtraCostAcrossReceipts() {
        fixture.createPo()
        fixture.chargeService.create(fixture.chargeRequest("PCC-1", allocationMethod = CostAllocationMethod.BY_QUANTITY))
        fixture.chargeService.post("PCC-1")

        stubInboundOk("RO-1")
        createRo("RO-1", Triple("PO-1", "SKU-1", 6))
        fixture.receiveOrderService.confirm("RO-1")
        stubInboundOk("RO-2")
        createRo("RO-2", Triple("PO-1", "SKU-1", 4))
        fixture.receiveOrderService.confirm("RO-2")

        val first = fixture.receiveOrderRepository.findByCode("RO-1")!!.items.single()
        // SKU-1 分摊 66.6667；首笔 6 件继承 66.6667 × 6 / 10 = 40.0000
        assertThat(first.totalCostBase).isEqualByComparingTo("160")
        assertThat(first.unitExtraCostBase).isEqualByComparingTo("6.666667")
        assertThat(first.unitLandedCostBase).isEqualByComparingTo("26.666667")
        val last = fixture.receiveOrderRepository.findByCode("RO-2")!!.items.single()
        // 末笔吞尾差：(200 + 66.6667) − 160 = 106.6667
        assertThat(last.totalCostBase).isEqualByComparingTo("106.6667")
        assertThat(first.totalCostBase.add(last.totalCostBase)).isEqualByComparingTo("266.6667")
    }

    @Test
    @DisplayName("confirm：同一收货单内同一采购单行出现两行时成本按行顺序连续累计")
    fun shouldAccumulateCostForDuplicatedLinesWithinOneReceiveOrder() {
        fixture.createPo(items = listOf(Triple("SKU-1", 6, "10.0005")))
        stubInboundOk("RO-1")
        createRo("RO-1", Triple("PO-1", "SKU-1", 3), Triple("PO-1", "SKU-1", 3))

        fixture.receiveOrderService.confirm("RO-1")

        val totals = fixture.receiveOrderRepository.findByCode("RO-1")!!.items.map { it.totalCostBase }
        // 首笔 30.0015 不收满；末笔吞尾差：60.0030 − 30.0015
        assertThat(totals).containsExactly(BigDecimal("30.0015"), BigDecimal("30.0015"))
        val inbound = capturedInboundRequests().single()
        assertThat(inbound.items.single().quantity).isEqualTo(6)
        assertThat(inbound.items.single().totalCostBase).isEqualByComparingTo("60.0030")
        assertThat(inbound.items.single().unitCostBase).isEqualByComparingTo("10.000500")
    }

    @Test
    @DisplayName("confirm：同一 SKU 来自多张采购单时按数量加权汇聚为一条入库成本行")
    fun shouldAggregateSameSkuAcrossPurchaseOrders() {
        fixture.createPo(code = "PO-A", items = listOf(Triple("SKU-1", 5, "10.00")))
        fixture.createPo(code = "PO-B", items = listOf(Triple("SKU-1", 5, "30.00")))
        stubInboundOk("RO-1")
        createRo("RO-1", Triple("PO-A", "SKU-1", 2), Triple("PO-B", "SKU-1", 3))

        fixture.receiveOrderService.confirm("RO-1")

        val inbound = capturedInboundRequests().single()
        assertThat(inbound.items).hasSize(1)
        // (10 × 2 + 30 × 3) / 5 = 22
        assertThat(inbound.items.single().quantity).isEqualTo(5)
        assertThat(inbound.items.single().totalCostBase).isEqualByComparingTo("110.0000")
        assertThat(inbound.items.single().unitCostBase).isEqualByComparingTo("22.000000")
    }

    @Test
    @DisplayName("confirm：同一收货单关联的采购单币种或汇率不一致时返回 4020，且不触发入库")
    fun shouldRejectMixedCurrencyAcrossPurchaseOrders() {
        fixture.createPo(code = "PO-CNY")
        fixture.createPo(code = "PO-USD", currencyCode = "USD", exchangeRate = BigDecimal("7.2"))
        fixture.createPo(code = "PO-USD-2", currencyCode = "USD", exchangeRate = BigDecimal("7.25"))
        createRo("RO-MIX", Triple("PO-CNY", "SKU-1", 1), Triple("PO-USD", "SKU-1", 1))
        createRo("RO-RATE", Triple("PO-USD", "SKU-1", 1), Triple("PO-USD-2", "SKU-1", 1))

        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) { fixture.receiveOrderService.confirm("RO-MIX") }
        assertBusinessError(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID) { fixture.receiveOrderService.confirm("RO-RATE") }

        verify(inventoryFeignClient, never()).createInboundOrder(anyInboundRequest())
        assertThat(fixture.receiveOrderRepository.findByCode("RO-MIX")!!.status).isEqualTo(ReceiveOrderStatus.DRAFT)
    }

    @Test
    @DisplayName("confirm：入库失败时不固化成本、不推进采购单，收货单保持草稿可重试")
    fun shouldNotFixCostWhenInboundFails() {
        fixture.createPo()
        Mockito.`when`(inventoryFeignClient.createInboundOrder(anyInboundRequest()))
            .thenReturn(ResponseDto.error(500, "inventory 不可用"))
        createRo("RO-1", Triple("PO-1", "SKU-1", 4))

        assertBusinessError(BusinessException.RO_INBOUND_FAILED) { fixture.receiveOrderService.confirm("RO-1") }

        val roLine = fixture.receiveOrderRepository.findByCode("RO-1")!!.items.single()
        assertThat(roLine.totalCostBase).isEqualByComparingTo("0")
        assertThat(roLine.unitLandedCostBase).isEqualByComparingTo("0")
        assertThat(fixture.purchaseOrderService.findByCode("PO-1")!!.status).isEqualTo(PurchaseOrderStatus.SHIPPED)
    }

    @Test
    @DisplayName("confirm：应付明细按原币含税总额生成，并透传币种、锁定汇率、本位币金额与税额")
    fun shouldPublishSettlementWithCurrencyAndTax() {
        // 含税单价 113、税率 13%：收 3 件含税 339、未税 300、税额 39
        fixture.createPo(
            items = listOf(Triple("SKU-1", 5, "113.00")),
            currencyCode = "USD",
            exchangeRate = BigDecimal("7.2"),
            taxIncluded = true,
            taxRate = BigDecimal("0.13"),
        )
        stubInboundOk("RO-1")
        createRo("RO-1", Triple("PO-1", "SKU-1", 3))

        fixture.receiveOrderService.confirm("RO-1")

        val payload = fixture.recordingPublisher.ofType<PurchaseInboundSettlementRequested>().single().payload
        assertThat(payload.itemCode).isEqualTo("SI-IB-RO-1")
        assertThat(payload.direction).isEqualTo(SettlementDirection.PAYABLE)
        assertThat(payload.amount).isEqualByComparingTo("339")
        assertThat(payload.taxAmount).isEqualByComparingTo("39")
        assertThat(payload.currencyCode).isEqualTo("USD")
        assertThat(payload.exchangeRate).isEqualByComparingTo("7.2")
        assertThat(payload.amountBase).isEqualByComparingTo("2440.80")
        // 存货成本取未税口径：300 × 7.2 = 2160
        assertThat(fixture.receiveOrderRepository.findByCode("RO-1")!!.items.single().totalCostBase).isEqualByComparingTo("2160.0000")
    }

    @Test
    @DisplayName("confirm：零金额入库不生成应付明细")
    fun shouldSkipSettlementWhenAmountIsZero() {
        fixture.createPo()
        val po = fixture.purchaseOrderService.findByCode("PO-1")!!
        po.items.forEach { it.unitPrice = BigDecimal.ZERO }
        stubInboundOk("RO-1")
        createRo("RO-1", Triple("PO-1", "SKU-1", 4))

        fixture.receiveOrderService.confirm("RO-1")

        assertThat(fixture.recordingPublisher.ofType<PurchaseInboundSettlementRequested>()).isEmpty()
    }

    @Test
    @DisplayName("confirm：没有明细的收货单无法确认，返回采购单不存在")
    fun shouldRejectReceiveOrderWithoutItems() {
        fixture.receiveOrderRepository.save(ReceiveOrder().apply {
            receiveOrderCode = "RO-EMPTY"
            supplierCode = "SUP-1"
            warehouseCode = "WH-1"
        })

        assertBusinessError(BusinessException.PO_NOT_FOUND) { fixture.receiveOrderService.confirm("RO-EMPTY") }
    }
}
