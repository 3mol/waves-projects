package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.ReturnItemRequest
import cc.miaooo.waves.purchase.entity.IDENTITY_EXCHANGE_RATE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

/** 采购退货成本透传：退货单价折算本位币未税成本并传给退货出库单，结算冲抵透传币种口径。 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseReturnCostTest {

    @Mock
    private lateinit var goodsFeignClient: GoodsFeignClient

    @Mock
    private lateinit var inventoryFeignClient: InventoryFeignClient

    private lateinit var fixture: PurchaseCostFixture

    @BeforeEach
    fun setUp() {
        fixture = PurchaseCostFixture(goodsFeignClient, inventoryFeignClient)
    }

    private fun dummyOutbound() = CreateOutboundOrderRequest(
        outboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "PURCHASE_RETURN", sourceCode = "stub", items = emptyList(),
    )

    private fun anyOutbound(): CreateOutboundOrderRequest =
        ArgumentMatchers.any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound()

    private fun stubOutboundOk() {
        Mockito.`when`(inventoryFeignClient.createOutboundOrder(anyOutbound()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        Mockito.`when`(inventoryFeignClient.confirmOutboundOrder(anyString()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    /** 已全部收货的采购单 + 一张待确认的退货单（退 [returnQty] 件，退货单价 [unitPrice]）。 */
    private fun givenSubmittedReturn(
        poCode: String = "PO-1",
        returnQty: Int = 5,
        unitPrice: String = "10.00",
        warehouses: List<Pair<String, Int>> = listOf("WH-1" to 5),
    ): String {
        for ((warehouseCode, quantity) in warehouses) {
            fixture.confirmReceiveOrder("RO-$warehouseCode", poCode, "SKU-1" to quantity, warehouseCode = warehouseCode)
        }
        val returnCode = "PR-1"
        fixture.purchaseReturnService.create(
            CreatePurchaseReturnRequest(
                returnCode = returnCode,
                supplierCode = "SUP-1",
                purchaseOrderCode = poCode,
                items = listOf(ReturnItemRequest("SKU-1", returnQty, BigDecimal(unitPrice))),
            ),
        )
        fixture.purchaseReturnService.submit(returnCode)
        fixture.recordingPublisher.events.clear()
        return returnCode
    }

    private fun capturedOutboundRequests(): List<CreateOutboundOrderRequest> {
        val captor = ArgumentCaptor.forClass(CreateOutboundOrderRequest::class.java)
        verify(inventoryFeignClient, times(1)).createOutboundOrder(captor.capture() ?: dummyOutbound())
        return captor.allValues
    }

    @Test
    @DisplayName("confirm：继承采购单币种口径并持久化，退货出库单行携带本位币未税成本")
    fun shouldPassThroughReturnCostToOutboundOrder() {
        fixture.createPo(items = listOf(Triple("SKU-1", 5, "10.00")))
        val returnCode = givenSubmittedReturn()
        stubOutboundOk()

        fixture.purchaseReturnService.confirm(returnCode)

        val persisted = fixture.purchaseReturnService.findByCode(returnCode)!!
        assertThat(persisted.status).isEqualTo(PurchaseReturnStatus.RETURNED)
        assertThat(persisted.currencyCode).isEqualTo("CNY")
        assertThat(persisted.exchangeRate).isEqualTo(IDENTITY_EXCHANGE_RATE)
        assertThat(persisted.taxIncluded).isFalse()
        assertThat(persisted.taxRate).isEqualTo(BigDecimal("0.0000"))

        val outbound = capturedOutboundRequests().single()
        assertThat(outbound.outboundOrderCode).isEqualTo("OB-PR-PR-1")
        assertThat(outbound.items).hasSize(1)
        val item = outbound.items.single()
        assertThat(item.skuCode).isEqualTo("SKU-1")
        assertThat(item.quantity).isEqualTo(5)
        assertThat(item.unitCostBase).isEqualByComparingTo("10")
        assertThat(item.totalCostBase).isEqualByComparingTo("50")
        assertThat(item.currencyCode).isEqualTo("CNY")
        assertThat(item.exchangeRate).isEqualByComparingTo("1")
    }

    @Test
    @DisplayName("confirm：含税采购单的退货单价先剔除可抵扣税，再折算为本位币未税退货成本")
    fun shouldConvertTaxIncludedPriceToExclTaxCost() {
        fixture.createPo(
            items = listOf(Triple("SKU-1", 5, "113.00")),
            taxIncluded = true,
            taxRate = BigDecimal("0.13"),
        )
        val returnCode = givenSubmittedReturn(unitPrice = "113.00")
        stubOutboundOk()

        fixture.purchaseReturnService.confirm(returnCode)

        val item = capturedOutboundRequests().single().items.single()
        // 565 / 1.13 = 500 → 未税单价 100
        assertThat(item.unitCostBase).isEqualByComparingTo("100")
        assertThat(item.totalCostBase).isEqualByComparingTo("500")
        val persisted = fixture.purchaseReturnService.findByCode(returnCode)!!
        assertThat(persisted.taxIncluded).isTrue()
        assertThat(persisted.taxRate).isEqualTo(BigDecimal("0.1300"))
    }

    @Test
    @DisplayName("confirm：外币采购单的退货成本按锁定汇率折算本位币，出库单行透传原币与汇率")
    fun shouldConvertForeignCurrencyCost() {
        fixture.createPo(
            items = listOf(Triple("SKU-1", 5, "100.1234")),
            currencyCode = "USD",
            exchangeRate = BigDecimal("7.2"),
        )
        val returnCode = givenSubmittedReturn(unitPrice = "100.1234")
        stubOutboundOk()

        fixture.purchaseReturnService.confirm(returnCode)

        val item = capturedOutboundRequests().single().items.single()
        assertThat(item.unitCostBase).isEqualByComparingTo("720.888480")
        assertThat(item.totalCostBase).isEqualByComparingTo("3604.4424")
        assertThat(item.currencyCode).isEqualTo("USD")
        assertThat(item.exchangeRate).isEqualByComparingTo("7.2")
        val persisted = fixture.purchaseReturnService.findByCode(returnCode)!!
        assertThat(persisted.currencyCode).isEqualTo("USD")
        assertThat(persisted.exchangeRate).isEqualTo(BigDecimal("7.200000"))
    }

    @Test
    @DisplayName("confirm：多仓收货时按各仓退货分摊量分别计算总成本")
    fun shouldAllocateCostPerWarehouseTake() {
        fixture.createPo(items = listOf(Triple("SKU-1", 5, "10.00")))
        val returnCode = givenSubmittedReturn(warehouses = listOf("WH-A" to 3, "WH-B" to 2))
        stubOutboundOk()

        fixture.purchaseReturnService.confirm(returnCode)

        val captor = ArgumentCaptor.forClass(CreateOutboundOrderRequest::class.java)
        verify(inventoryFeignClient, times(2)).createOutboundOrder(captor.capture() ?: dummyOutbound())
        val byCode = captor.allValues.associateBy { it.outboundOrderCode }
        val whA = byCode.getValue("OB-PR-PR-1-WH-A").items.single()
        val whB = byCode.getValue("OB-PR-PR-1-WH-B").items.single()
        assertThat(whA.quantity).isEqualTo(3)
        assertThat(whA.totalCostBase).isEqualByComparingTo("30")
        assertThat(whB.quantity).isEqualTo(2)
        assertThat(whB.totalCostBase).isEqualByComparingTo("20")
        assertThat(listOf(whA.unitCostBase, whB.unitCostBase)).containsOnly(BigDecimal("10.000000"))
    }

    @Test
    @DisplayName("confirm：未关联采购单的退货按人民币未税处理，退货单价即成本，不出库")
    fun shouldUseDefaultCurrencyWhenNoPoLinked() {
        fixture.stubSkus("SKU-2")
        fixture.purchaseReturnService.create(
            CreatePurchaseReturnRequest(
                returnCode = "PR-NOPO",
                supplierCode = "SUP-1",
                purchaseOrderCode = null,
                items = listOf(ReturnItemRequest("SKU-2", 2, BigDecimal("3.5000"))),
            ),
        )
        fixture.purchaseReturnService.submit("PR-NOPO")

        fixture.purchaseReturnService.confirm("PR-NOPO")

        val persisted = fixture.purchaseReturnService.findByCode("PR-NOPO")!!
        assertThat(persisted.currencyCode).isEqualTo("CNY")
        assertThat(persisted.exchangeRate).isEqualTo(IDENTITY_EXCHANGE_RATE)
        assertThat(persisted.taxIncluded).isFalse()
        assertThat(persisted.taxRate).isEqualByComparingTo("0")
        Mockito.verifyNoInteractions(inventoryFeignClient)
        val payload = fixture.recordingPublisher.ofType<PurchaseReturnSettlementRequested>().single().payload
        assertThat(payload.amount).isEqualByComparingTo("-7")
        assertThat(payload.currencyCode).isEqualTo("CNY")
        assertThat(payload.amountBase).isEqualByComparingTo("-7")
        assertThat(payload.taxAmount).isEqualByComparingTo("0")
    }

    @Test
    @DisplayName("confirm：应付冲抵为负数原币含税金额，并透传币种、汇率、本位币金额与负数税额")
    fun shouldPublishNegatedSettlementWithCurrencyAndTax() {
        fixture.createPo(
            items = listOf(Triple("SKU-1", 5, "113.00")),
            currencyCode = "USD",
            exchangeRate = BigDecimal("7.2"),
            taxIncluded = true,
            taxRate = BigDecimal("0.13"),
        )
        val returnCode = givenSubmittedReturn(returnQty = 3, unitPrice = "113.00")
        stubOutboundOk()

        fixture.purchaseReturnService.confirm(returnCode)

        val event = fixture.recordingPublisher.ofType<PurchaseReturnSettlementRequested>().single()
        val payload = event.payload
        assertThat(event.aggregateId).isEqualTo("PR-1")
        assertThat(payload.itemCode).isEqualTo("SI-PR-PR-1")
        assertThat(payload.direction).isEqualTo(SettlementDirection.PAYABLE)
        assertThat(payload.amount).isEqualByComparingTo("-339")
        assertThat(payload.taxAmount).isEqualByComparingTo("-39")
        assertThat(payload.currencyCode).isEqualTo("USD")
        assertThat(payload.exchangeRate).isEqualByComparingTo("7.2")
        assertThat(payload.amountBase).isEqualByComparingTo("-2440.80")
    }

    @Test
    @DisplayName("confirm：出库失败时退货单保持 SUBMITTED 且不写入继承的币种口径，恢复后可重试")
    fun shouldNotInheritCurrencyWhenOutboundFails() {
        fixture.createPo(items = listOf(Triple("SKU-1", 5, "10.00")), currencyCode = "USD", exchangeRate = BigDecimal("7.2"))
        val returnCode = givenSubmittedReturn()
        Mockito.`when`(inventoryFeignClient.createOutboundOrder(anyOutbound()))
            .thenReturn(ResponseDto.error(5004, "可用库存不足"))

        assertBusinessError(BusinessException.RETURN_OUTBOUND_FAILED) { fixture.purchaseReturnService.confirm(returnCode) }

        val persisted = fixture.purchaseReturnService.findByCode(returnCode)!!
        assertThat(persisted.status).isEqualTo(PurchaseReturnStatus.SUBMITTED)
        assertThat(persisted.currencyCode).isEqualTo("CNY")
        assertThat(persisted.exchangeRate).isEqualTo(IDENTITY_EXCHANGE_RATE)
        assertThat(fixture.recordingPublisher.ofType<PurchaseReturnSettlementRequested>()).isEmpty()

        // 覆盖失败桩后重试：恰好完成一次
        Mockito.`when`(inventoryFeignClient.createOutboundOrder(anyOutbound()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        Mockito.`when`(inventoryFeignClient.confirmOutboundOrder(anyString()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        fixture.purchaseReturnService.confirm(returnCode)

        assertThat(fixture.purchaseReturnService.findByCode(returnCode)!!.status).isEqualTo(PurchaseReturnStatus.RETURNED)
        assertThat(fixture.purchaseReturnService.findByCode(returnCode)!!.currencyCode).isEqualTo("USD")
        assertThat(fixture.recordingPublisher.ofType<PurchaseReturnSettlementRequested>()).hasSize(1)
    }
}
