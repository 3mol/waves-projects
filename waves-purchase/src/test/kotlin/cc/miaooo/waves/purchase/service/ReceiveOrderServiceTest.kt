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
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@Tag("purchase")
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

    // —— create 校验补测 ——

    private fun createRequestOf(
        roCode: String,
        poCode: String,
        skuCode: String,
        qty: Int,
        supplierCode: String = "SUP-1",
        warehouseCode: String = "WH-1",
    ) = CreateReceiveOrderRequest(
        receiveOrderCode = roCode,
        supplierCode = supplierCode,
        warehouseCode = warehouseCode,
        items = listOf(ReceiveOrderItemRequest(poCode, skuCode, qty)),
    )

    @Test
    @DisplayName("create：收货单编码重复时被拒绝")
    fun shouldRejectDuplicateCodeOnCreate() {
        givenShippedPo("PO-D", "SKU-1", 5)
        createRo("RO-D", "PO-D", "SKU-1", 3)

        // 重复编码在第一道校验即被拒，直接调 service.create 避免重复注册仓库 stub
        val e = assertThrows(BusinessException::class.java) {
            service.create(createRequestOf("RO-D", "PO-D", "SKU-1", 1))
        }
        assertThat(e.code).isEqualTo(BusinessException.RO_CODE_DUPLICATE)
    }

    @Test
    @DisplayName("create：供应商不存在时被拒绝")
    fun shouldRejectUnknownSupplierOnCreate() {
        givenShippedPo("PO-S", "SKU-1", 5)

        // 供应商校验先于仓库校验（RO_CODE_DUPLICATE → SUPPLIER_NOT_FOUND → 仓库），无需仓库 stub
        val e = assertThrows(BusinessException::class.java) {
            service.create(createRequestOf("RO-S", "PO-S", "SKU-1", 1, supplierCode = "SUP-NOPE"))
        }
        assertThat(e.code).isEqualTo(BusinessException.SUPPLIER_NOT_FOUND)
    }

    @Test
    @DisplayName("create：采购单不存在时被拒绝")
    fun shouldRejectUnknownPoOnCreate() {
        stubWarehouseOk()

        val e = assertThrows(BusinessException::class.java) {
            service.create(createRequestOf("RO-P", "PO-NOPE", "SKU-1", 1))
        }
        assertThat(e.code).isEqualTo(BusinessException.PO_NOT_FOUND)
    }

    @Test
    @DisplayName("create：采购单未发运时不可收货")
    fun shouldRejectNonShippedPoOnCreate() {
        stubSkus("SKU-1")
        purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-DRAFT",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 5, BigDecimal("10.00"))),
            )
        )
        stubWarehouseOk()

        val e = assertThrows(BusinessException::class.java) {
            service.create(createRequestOf("RO-ST", "PO-DRAFT", "SKU-1", 1))
        }
        assertThat(e.code).isEqualTo(BusinessException.PO_STATUS_INVALID)
    }

    @Test
    @DisplayName("create：采购单项不含该SKU或超收时被拒绝")
    fun shouldRejectUnknownSkuLineAndOverReceiveOnCreate() {
        givenShippedPo("PO-Q", "SKU-1", 5)
        stubWarehouseOk()

        val e1 = assertThrows(BusinessException::class.java) {
            service.create(createRequestOf("RO-Q1", "PO-Q", "SKU-OTHER", 1))
        }
        assertThat(e1.code).isEqualTo(BusinessException.PO_NOT_FOUND)

        val e2 = assertThrows(BusinessException::class.java) {
            service.create(createRequestOf("RO-Q2", "PO-Q", "SKU-1", 6))
        }
        assertThat(e2.code).isEqualTo(BusinessException.RECEIVE_QTY_EXCEED)
    }

    @Test
    @DisplayName("confirm：非草稿收货单再次确认被拒绝")
    fun shouldRejectConfirmTwice() {
        givenShippedPo("PO-R", "SKU-1", 5)
        stubInboundOk("IB-RO-R")
        createRo("RO-R", "PO-R", "SKU-1", 5)
        service.confirm("RO-R")

        val e = assertThrows(BusinessException::class.java) { service.confirm("RO-R") }
        assertThat(e.code).isEqualTo(BusinessException.PO_STATUS_INVALID)
    }

    @Test
    @DisplayName("confirm：零金额入库不发布结算事件（免费样品场景）")
    fun shouldSkipSettlementEventWhenZeroAmount() {
        givenShippedPo("PO-Z", "SKU-1", 5)
        // 模拟免费样品：PO 行单价与总额均改为 0（正常编排走 create 时会算入总额）
        val po = purchaseOrderService.findByCode("PO-Z")!!
        po.items[0].unitPrice = BigDecimal.ZERO
        po.totalAmount = BigDecimal.ZERO
        stubInboundOk("IB-RO-Z")
        createRo("RO-Z", "PO-Z", "SKU-1", 5)

        service.confirm("RO-Z")

        // 未 stub isTransactional（默认 false）→ 覆盖非事务分支；total=0 早退不发布
        Mockito.verify(eventPublisher, Mockito.never()).publish(anySettlementEvent())
    }

    private fun anySettlementEvent(): cc.miaooo.waves.common.event.DomainEvent<*, *> =
        org.mockito.ArgumentMatchers.any(cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested::class.java)
            ?: cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested(
                "stub",
                cc.miaooo.waves.common.event.SettlementItemPayload(
                    itemCode = "stub",
                    direction = cc.miaooo.waves.common.enum.SettlementDirection.PAYABLE,
                    counterpartyType = cc.miaooo.waves.common.enum.CounterpartyType.SUPPLIER,
                    counterpartyCode = "stub",
                    sourceType = cc.miaooo.waves.common.enum.SettlementSourceType.PURCHASE_INBOUND,
                    sourceCode = "stub",
                    amount = BigDecimal.ZERO,
                ),
            )
}
