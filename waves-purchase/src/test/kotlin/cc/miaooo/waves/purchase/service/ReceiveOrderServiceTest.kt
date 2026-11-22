package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.CreateReceiveOrderRequest
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.ReceiveOrderItemRequest
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemoryReceiveOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@ExtendWith(MockitoExtension::class)
class ReceiveOrderServiceTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient
    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var purchaseOrderService: PurchaseOrderService
    private lateinit var receiveOrderRepository: InMemoryReceiveOrderRepository
    private lateinit var service: ReceiveOrderService

    @BeforeEach
    fun setUp() {
        val supplierService = SupplierService(InMemorySupplierRepository())
        supplierService.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        purchaseOrderService = PurchaseOrderService(
            InMemoryPurchaseOrderRepository(), supplierService, goodsFeignClient
        )
        receiveOrderRepository = InMemoryReceiveOrderRepository()
        service = ReceiveOrderService(
            receiveOrderRepository, purchaseOrderService, supplierService,
            inventoryFeignClient, eventPublisher
        )
    }

    private fun stubSkus(vararg skuCodes: String) {
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) })
        )
    }

    private fun givenShippedPo(poCode: String, skuCode: String, qty: Int) {
        stubSkus(skuCode)
        purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = poCode,
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest(skuCode, qty, BigDecimal("10.00")))
            )
        )
        purchaseOrderService.submit(poCode)
        purchaseOrderService.confirm(poCode)
        purchaseOrderService.ship(poCode)
    }

    private fun stubWarehouseOk() {
        Mockito.`when`(inventoryFeignClient.getWarehouseByCode("WH-1"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-1")))
    }

    private fun stubInboundOk(inboundCode: String) {
        Mockito.`when`(inventoryFeignClient.createInboundOrder(anyInboundRequest()))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        Mockito.`when`(inventoryFeignClient.confirmInboundOrder(inboundCode))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
    }

    private fun createRo(roCode: String, poCode: String, skuCode: String, qty: Int) {
        stubWarehouseOk()
        service.create(
            CreateReceiveOrderRequest(
                receiveOrderCode = roCode,
                supplierCode = "SUP-1",
                warehouseCode = "WH-1",
                items = listOf(ReceiveOrderItemRequest(poCode, skuCode, qty))
            )
        )
    }

    @Test
    fun `second receive order confirm is rejected when combined quantity exceeds ordered`() {
        givenShippedPo("PO-1", "SKU-1", 7)
        stubInboundOk("IB-RO-1")
        // RO1/RO2 创建时剩余待收量都是 7，各自通过 create 校验（合计 10 > 7）
        createRo("RO-1", "PO-1", "SKU-1", 5)
        createRo("RO-2", "PO-1", "SKU-1", 5)

        service.confirm("RO-1")

        val po = purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items[0].receivedQuantity).isEqualTo(5)
        assertThat(po.status).isEqualTo(PurchaseOrderStatus.PARTIAL_RECEIVED)

        // RO2 确认时重跑校验：剩余待收 2 < 5，第二单被拒
        val ex = assertThrows(BusinessException::class.java) { service.confirm("RO-2") }
        assertThat(ex.code).isEqualTo(BusinessException.RECEIVE_QTY_EXCEED)

        assertThat(po.items[0].receivedQuantity).isEqualTo(5)
        assertThat(receiveOrderRepository.findByCode("RO-2")!!.status).isEqualTo(ReceiveOrderStatus.DRAFT)
    }

    @Test
    fun `inventory failure leaves no phantom receive and retry does not double-accumulate`() {
        givenShippedPo("PO-2", "SKU-2", 5)
        createRo("RO-3", "PO-2", "SKU-2", 5)

        // inventory 创建入库单失败（业务码非 200）
        Mockito.`when`(inventoryFeignClient.createInboundOrder(anyInboundRequest()))
            .thenReturn(ResponseDto.error(500, "inventory 不可用"))

        val ex = assertThrows(BusinessException::class.java) { service.confirm("RO-3") }

        assertThat(ex.code).isEqualTo(BusinessException.RO_INBOUND_FAILED)
        // PO 侧零变更：无幻影收货
        val po = purchaseOrderService.findByCode("PO-2")!!
        assertThat(po.items[0].receivedQuantity).isEqualTo(0)
        assertThat(po.status).isEqualTo(PurchaseOrderStatus.SHIPPED)
        assertThat(receiveOrderRepository.findByCode("RO-3")!!.status).isEqualTo(ReceiveOrderStatus.DRAFT)

        // 恢复 inventory 后重试：恰好累加一次，不重复
        stubInboundOk("IB-RO-3")
        service.confirm("RO-3")

        assertThat(po.items[0].receivedQuantity).isEqualTo(5)
        assertThat(po.status).isEqualTo(PurchaseOrderStatus.FULLY_RECEIVED)
        assertThat(receiveOrderRepository.findByCode("RO-3")!!.status).isEqualTo(ReceiveOrderStatus.CONFIRMED)
    }

    @Test
    fun `warehouse check failure reports the dedicated warehouse error code`() {
        givenShippedPo("PO-3", "SKU-3", 5)
        Mockito.`when`(inventoryFeignClient.getWarehouseByCode("WH-404"))
            .thenReturn(ResponseDto.error(5001, "仓库不存在"))

        val ex = assertThrows(BusinessException::class.java) {
            service.create(
                CreateReceiveOrderRequest(
                    receiveOrderCode = "RO-4",
                    supplierCode = "SUP-1",
                    warehouseCode = "WH-404",
                    items = listOf(ReceiveOrderItemRequest("PO-3", "SKU-3", 5))
                )
            )
        }

        assertThat(ex.code).isEqualTo(BusinessException.RO_WAREHOUSE_NOT_FOUND)
    }

    @Test
    fun `stats and status filter reflect draft and confirmed receive orders`() {
        givenShippedPo("PO-4", "SKU-4", 10)
        stubInboundOk("IB-RO-5")
        createRo("RO-5", "PO-4", "SKU-4", 4)
        createRo("RO-6", "PO-4", "SKU-4", 3)
        service.confirm("RO-5")

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(2)
        assertThat(stats.byStatus[ReceiveOrderStatus.CONFIRMED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ReceiveOrderStatus.DRAFT.name]).isEqualTo(1)

        val drafts = service.list(PageRequest.of(0, 10), listOf(ReceiveOrderStatus.DRAFT))
        assertThat(drafts.total).isEqualTo(1)
        assertThat(drafts.content.single().receiveOrderCode).isEqualTo("RO-6")

        val confirmed = service.list(PageRequest.of(0, 10), listOf(ReceiveOrderStatus.CONFIRMED))
        assertThat(confirmed.total).isEqualTo(1)
        assertThat(confirmed.content.single().receiveOrderCode).isEqualTo("RO-5")
    }

    private fun anyInboundRequest(): CreateInboundOrderRequest =
        org.mockito.ArgumentMatchers.any(CreateInboundOrderRequest::class.java) ?: dummyInboundRequest()

    private fun dummyInboundRequest() = CreateInboundOrderRequest(
        inboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "PURCHASE_RECEIVE", sourceCode = "stub", items = emptyList()
    )
}
