package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.ReturnItemRequest
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseReturnRepository
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemoryReceiveOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@ExtendWith(MockitoExtension::class)
class PurchaseReturnServiceTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient
    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var purchaseOrderService: PurchaseOrderService
    private lateinit var receiveOrderRepository: InMemoryReceiveOrderRepository
    private lateinit var purchaseReturnRepository: InMemoryPurchaseReturnRepository
    private lateinit var service: PurchaseReturnService

    @BeforeEach
    fun setUp() {
        val supplierService = SupplierService(InMemorySupplierRepository())
        supplierService.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        purchaseOrderService = PurchaseOrderService(
            InMemoryPurchaseOrderRepository(), supplierService, goodsFeignClient
        )
        receiveOrderRepository = InMemoryReceiveOrderRepository()
        purchaseReturnRepository = InMemoryPurchaseReturnRepository()
        service = PurchaseReturnService(
            purchaseReturnRepository, supplierService, purchaseOrderService,
            receiveOrderRepository, goodsFeignClient, inventoryFeignClient, eventPublisher
        )
    }

    private fun stubSkus(vararg skuCodes: String) {
        `when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) })
        )
    }

    /** 建一张 ordered=qty 的采购单，并把已收量直接置为 received（同时落一张 WH 的确认收货记录）。 */
    private fun givenReceivedPo(poCode: String, skuCode: String, ordered: Int, received: Int, vararg warehouses: Pair<String, Int>) {
        stubSkus(skuCode)
        purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = poCode,
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest(skuCode, ordered, BigDecimal("10.00")))
            )
        )
        val po = purchaseOrderService.findByCode(poCode)!!
        po.items[0].receivedQuantity = received
        warehouses.forEach { (wh, qty) ->
            receiveOrderRepository.save(ReceiveOrder().apply {
                receiveOrderCode = "RO-${poCode}-$wh"
                supplierCode = "SUP-1"
                warehouseCode = wh
                status = ReceiveOrderStatus.CONFIRMED
                items = mutableListOf(ReceiveOrderItem(poCode, skuCode, qty))
            })
        }
    }

    private fun createReturn(returnCode: String, poCode: String?, skuCode: String, qty: Int) {
        service.create(
            CreatePurchaseReturnRequest(
                returnCode = returnCode,
                supplierCode = "SUP-1",
                purchaseOrderCode = poCode,
                items = listOf(ReturnItemRequest(skuCode, qty, BigDecimal("10.00")))
            )
        )
    }

    private fun stubOutboundOk() {
        `when`(inventoryFeignClient.createOutboundOrder(anyOutbound()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.confirmOutboundOrder(org.mockito.ArgumentMatchers.anyString()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    @Test
    fun `create is rejected once cumulative returned quantity reaches received`() {
        givenReceivedPo("PO-1", "SKU-1", ordered = 5, received = 5, "WH-1" to 5)
        stubOutboundOk()

        createReturn("PR-1", "PO-1", "SKU-1", 5)
        service.submit("PR-1")
        service.confirm("PR-1")
        assertThat(purchaseReturnRepository.findByCode("PR-1")!!.status).isEqualTo(PurchaseReturnStatus.RETURNED)

        // 已退 5 = 已收 5，第二张退货单 create 被拒
        val ex = assertThrows(BusinessException::class.java) {
            createReturn("PR-2", "PO-1", "SKU-1", 5)
        }
        assertThat(ex.code).isEqualTo(BusinessException.RECEIVE_QTY_EXCEED)
    }

    @Test
    fun `confirm re-validates the cumulative cap for returns created before a sibling confirmation`() {
        givenReceivedPo("PO-2", "SKU-2", ordered = 5, received = 5, "WH-1" to 5)
        stubOutboundOk()
        // 两张各 5 的退货单在对方确认前创建（create 时累计已退均为 0，各自通过）
        createReturn("PR-3", "PO-2", "SKU-2", 5)
        createReturn("PR-4", "PO-2", "SKU-2", 5)
        service.submit("PR-3")
        service.submit("PR-4")

        service.confirm("PR-3")

        val ex = assertThrows(BusinessException::class.java) { service.confirm("PR-4") }
        assertThat(ex.code).isEqualTo(BusinessException.RECEIVE_QTY_EXCEED)
        assertThat(purchaseReturnRepository.findByCode("PR-4")!!.status).isEqualTo(PurchaseReturnStatus.SUBMITTED)
    }

    @Test
    fun `confirm creates and confirms a PURCHASE_RETURN outbound order for the received warehouse`() {
        givenReceivedPo("PO-3", "SKU-3", ordered = 5, received = 5, "WH-1" to 5)
        stubOutboundOk()
        createReturn("PR-5", "PO-3", "SKU-3", 5)
        service.submit("PR-5")

        service.confirm("PR-5")

        val captor = ArgumentCaptor.forClass(CreateOutboundOrderRequest::class.java)
        verify(inventoryFeignClient, times(1)).createOutboundOrder(captor.capture() ?: dummyOutbound())
        val request = captor.value
        assertThat(request.outboundOrderCode).isEqualTo("OB-PR-PR-5")
        assertThat(request.warehouseCode).isEqualTo("WH-1")
        assertThat(request.sourceType).isEqualTo("PURCHASE_RETURN")
        assertThat(request.sourceCode).isEqualTo("PR-5")
        assertThat(request.items).hasSize(1)
        assertThat(request.items[0].skuCode).isEqualTo("SKU-3")
        assertThat(request.items[0].quantity).isEqualTo(5)
        verify(inventoryFeignClient).confirmOutboundOrder("OB-PR-PR-5")
        assertThat(purchaseReturnRepository.findByCode("PR-5")!!.status).isEqualTo(PurchaseReturnStatus.RETURNED)
    }

    @Test
    fun `outbound creation failure fails confirm without half-committed state`() {
        givenReceivedPo("PO-4", "SKU-4", ordered = 5, received = 5, "WH-1" to 5)
        createReturn("PR-6", "PO-4", "SKU-4", 5)
        service.submit("PR-6")
        `when`(inventoryFeignClient.createOutboundOrder(anyOutbound()))
            .thenReturn(ResponseDto.error(5004, "可用库存不足"))

        val ex = assertThrows(BusinessException::class.java) { service.confirm("PR-6") }

        assertThat(ex.code).isEqualTo(BusinessException.RETURN_OUTBOUND_FAILED)
        assertThat(purchaseReturnRepository.findByCode("PR-6")!!.status).isEqualTo(PurchaseReturnStatus.SUBMITTED)
        verify(inventoryFeignClient, never()).confirmOutboundOrder(org.mockito.ArgumentMatchers.anyString())
    }

    @Test
    fun `multi-warehouse received records are allocated deterministically across outbound orders`() {
        givenReceivedPo("PO-5", "SKU-5", ordered = 5, received = 5, "WH-A" to 3, "WH-B" to 2)
        stubOutboundOk()
        createReturn("PR-7", "PO-5", "SKU-5", 5)
        service.submit("PR-7")

        service.confirm("PR-7")

        val captor = ArgumentCaptor.forClass(CreateOutboundOrderRequest::class.java)
        verify(inventoryFeignClient, times(2)).createOutboundOrder(captor.capture() ?: dummyOutbound())
        val byCode = captor.allValues.associateBy { it.outboundOrderCode }
        assertThat(byCode.keys).containsExactlyInAnyOrder("OB-PR-PR-7-WH-A", "OB-PR-PR-7-WH-B")
        assertThat(byCode.getValue("OB-PR-PR-7-WH-A").items.single().quantity).isEqualTo(3)
        assertThat(byCode.getValue("OB-PR-PR-7-WH-B").items.single().quantity).isEqualTo(2)
        verify(inventoryFeignClient).confirmOutboundOrder("OB-PR-PR-7-WH-A")
        verify(inventoryFeignClient).confirmOutboundOrder("OB-PR-PR-7-WH-B")
        assertThat(purchaseReturnRepository.findByCode("PR-7")!!.status).isEqualTo(PurchaseReturnStatus.RETURNED)
    }

    @Test
    fun `return without a linked purchase order skips inventory outbound`() {
        stubSkus("SKU-6")
        createReturn("PR-8", null, "SKU-6", 5)
        service.submit("PR-8")

        service.confirm("PR-8")

        assertThat(purchaseReturnRepository.findByCode("PR-8")!!.status).isEqualTo(PurchaseReturnStatus.RETURNED)
        verifyNoInteractions(inventoryFeignClient)
    }

    @Test
    fun `stats and status filter cover draft submitted and returned returns`() {
        stubSkus("SKU-7")
        createReturn("PR-S1", null, "SKU-7", 1)
        createReturn("PR-S2", null, "SKU-7", 1)
        service.submit("PR-S2")
        createReturn("PR-S3", null, "SKU-7", 1)
        service.submit("PR-S3")
        service.confirm("PR-S3")

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(3)
        assertThat(stats.byStatus[PurchaseReturnStatus.DRAFT.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseReturnStatus.SUBMITTED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseReturnStatus.RETURNED.name]).isEqualTo(1)

        val active = service.list(
            PageRequest.of(0, 10),
            listOf(PurchaseReturnStatus.DRAFT, PurchaseReturnStatus.SUBMITTED),
        )
        assertThat(active.total).isEqualTo(2)
        assertThat(active.content.map { it.returnCode }).containsExactlyInAnyOrder("PR-S1", "PR-S2")
    }

    private fun anyOutbound(): CreateOutboundOrderRequest =
        org.mockito.ArgumentMatchers.any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound()

    private fun dummyOutbound() = CreateOutboundOrderRequest(
        outboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "PURCHASE_RETURN", sourceCode = "stub", items = emptyList()
    )
}
