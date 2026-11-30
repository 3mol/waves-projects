package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.CreateReceiveOrderRequest
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.ReceiveOrderItemRequest
import cc.miaooo.waves.purchase.dto.ReturnItemRequest
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseReturnRepository
import cc.miaooo.waves.purchase.repository.InMemoryReceiveOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 并发单测辅助（与 waves-order 的 ConcurrencyTestSupport 同一模式）：
 * 双栅栏让 N 个任务真正同时进入临界段，压出 check-then-act 竞态窗口。
 */
fun runConcurrently(tasks: List<() -> Unit>): List<Throwable?> {
    val startGate = CountDownLatch(1)
    val readyGate = CountDownLatch(tasks.size)
    val doneGate = CountDownLatch(tasks.size)
    val outcomes: MutableList<Throwable?> = Collections.synchronizedList(MutableList(tasks.size) { null })
    val pool: ExecutorService = Executors.newFixedThreadPool(tasks.size)
    try {
        tasks.forEachIndexed { index, task ->
            pool.submit {
                readyGate.countDown()
                startGate.await()
                try {
                    task()
                } catch (t: Throwable) {
                    outcomes[index] = t
                } finally {
                    doneGate.countDown()
                }
            }
        }
        check(readyGate.await(5, TimeUnit.SECONDS)) { "并发任务未全部就绪" }
        startGate.countDown()
        check(doneGate.await(30, TimeUnit.SECONDS)) { "并发任务超时未完成" }
    } finally {
        pool.shutdownNow()
    }
    return outcomes.toList()
}

/**
 * #74 采购并发安全单测：
 * - 多线程并发收货防超收（confirm 时点重跑待收量校验拦截超额单）
 * - 并发采购退货防超退（confirm 时点重跑累计已退校验拦截超退单）
 * - 收货/退货单重复确认幂等（库存联动与结算事件只发生一次）
 */
@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseConcurrencyTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient
    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient

    /** 手写 fake 记录发布的结算事件（@Mock + any() 会因 Kotlin 非空参数 NPE） */
    private class RecordingPublisher : EventPublisher {
        val events = mutableListOf<DomainEvent<*, *>>()
        override fun publish(event: DomainEvent<*, *>) {
            events += event
        }
    }

    private lateinit var eventPublisher: RecordingPublisher
    private lateinit var purchaseOrderService: PurchaseOrderService
    private lateinit var receiveOrderRepository: InMemoryReceiveOrderRepository
    private lateinit var purchaseReturnRepository: InMemoryPurchaseReturnRepository
    private lateinit var receiveOrderService: ReceiveOrderService
    private lateinit var purchaseReturnService: PurchaseReturnService

    @BeforeEach
    fun setUp() {
        eventPublisher = RecordingPublisher()
        val supplierService = SupplierService(InMemorySupplierRepository())
        supplierService.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        purchaseOrderService = PurchaseOrderService(
            InMemoryPurchaseOrderRepository(), supplierService, goodsFeignClient,
        )
        receiveOrderRepository = InMemoryReceiveOrderRepository()
        purchaseReturnRepository = InMemoryPurchaseReturnRepository()
        receiveOrderService = ReceiveOrderService(
            receiveOrderRepository, purchaseOrderService, supplierService,
            inventoryFeignClient, eventPublisher,
        )
        purchaseReturnService = PurchaseReturnService(
            purchaseReturnRepository, supplierService, purchaseOrderService,
            receiveOrderRepository, goodsFeignClient, inventoryFeignClient, eventPublisher,
        )
    }

    private fun stubSkus(vararg skuCodes: String) {
        `when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) }),
        )
    }

    private fun givenShippedPo(poCode: String, skuCode: String, qty: Int) {
        stubSkus(skuCode)
        purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = poCode,
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest(skuCode, qty, BigDecimal("10.00"))),
            ),
        )
        purchaseOrderService.submit(poCode)
        purchaseOrderService.confirm(poCode)
        purchaseOrderService.ship(poCode)
    }

    private fun stubWarehouseOk() {
        `when`(inventoryFeignClient.getWarehouseByCode("WH-1"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-1")))
    }

    private fun stubInboundOk(vararg inboundCodes: String) {
        `when`(inventoryFeignClient.createInboundOrder(anyInboundRequest()))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        inboundCodes.forEach {
            `when`(inventoryFeignClient.confirmInboundOrder(it))
                .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        }
    }

    private fun stubOutboundOk() {
        `when`(inventoryFeignClient.createOutboundOrder(anyOutboundRequest()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.confirmOutboundOrder(org.mockito.ArgumentMatchers.anyString() ?: "stub"))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    private fun createRo(roCode: String, poCode: String, skuCode: String, qty: Int) {
        stubWarehouseOk()
        receiveOrderService.create(
            CreateReceiveOrderRequest(
                receiveOrderCode = roCode,
                supplierCode = "SUP-1",
                warehouseCode = "WH-1",
                items = listOf(ReceiveOrderItemRequest(poCode, skuCode, qty)),
            ),
        )
    }

    private fun createReturn(returnCode: String, poCode: String, skuCode: String, qty: Int) {
        purchaseReturnService.create(
            CreatePurchaseReturnRequest(
                returnCode = returnCode,
                supplierCode = "SUP-1",
                purchaseOrderCode = poCode,
                items = listOf(ReturnItemRequest(skuCode, qty, BigDecimal("10.00"))),
            ),
        )
    }

    private fun anyInboundRequest(): CreateInboundOrderRequest =
        org.mockito.ArgumentMatchers.any(CreateInboundOrderRequest::class.java) ?: dummyInboundRequest()

    private fun dummyInboundRequest() = CreateInboundOrderRequest(
        inboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "PURCHASE_RECEIVE", sourceCode = "stub", items = emptyList(),
    )

    private fun anyOutboundRequest(): CreateOutboundOrderRequest =
        org.mockito.ArgumentMatchers.any(CreateOutboundOrderRequest::class.java) ?: dummyOutboundRequest()

    private fun dummyOutboundRequest() = CreateOutboundOrderRequest(
        outboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "PURCHASE_RETURN", sourceCode = "stub", items = emptyList(),
    )

    @Test
    @DisplayName("并发收货防超收：已收 5/7 后并发确认 5 件与 2 件，仅 2 件单成功且累计恰为 7")
    fun shouldPreventOverReceivingUnderConcurrency() {
        givenShippedPo("PO-1", "SKU-1", 7)
        stubInboundOk("IB-RO-1", "IB-RO-3")
        createRo("RO-1", "PO-1", "SKU-1", 5)
        createRo("RO-2", "PO-1", "SKU-1", 5)
        createRo("RO-3", "PO-1", "SKU-1", 2)

        receiveOrderService.confirm("RO-1")

        // 剩余待收 2：RO-2（5 件）在任何时点校验都必然超收被拒；RO-3（2 件）是唯一可能的成功者
        val outcomes = runConcurrently(
            listOf(
                { receiveOrderService.confirm("RO-2") },
                { receiveOrderService.confirm("RO-3") },
            ),
        )

        // 若 RO-2 先拿到 confirmLock，PO 仍为 PARTIAL_RECEIVED，报 RECEIVE_QTY_EXCEED；
        // 若 RO-3 先拿到 confirmLock，PO 已推进为 FULLY_RECEIVED，RO-2 在状态校验阶段报 PO_STATUS_INVALID。
        val rejected = outcomes.filterIsInstance<BusinessException>()
            .filter {
                it.code == BusinessException.RECEIVE_QTY_EXCEED ||
                    it.code == BusinessException.PO_STATUS_INVALID
            }
        assertThat(rejected).hasSize(1)
        assertThat(outcomes.count { it == null }).isEqualTo(1)

        val po = purchaseOrderService.findByCode("PO-1")!!
        assertThat(po.items[0].receivedQuantity).isEqualTo(7)
        assertThat(po.status).isEqualTo(PurchaseOrderStatus.FULLY_RECEIVED)
        assertThat(receiveOrderRepository.findByCode("RO-2")!!.status).isEqualTo(ReceiveOrderStatus.DRAFT)
        assertThat(receiveOrderRepository.findByCode("RO-3")!!.status).isEqualTo(ReceiveOrderStatus.CONFIRMED)
    }

    @Test
    @DisplayName("并发退货防超退：已退 5/7 后并发确认 5 件与 2 件，仅 2 件单成功且累计恰为 7")
    fun shouldPreventOverReturningUnderConcurrency() {
        stubSkus("SKU-1")
        purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-2",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-1", 7, BigDecimal("10.00"))),
            ),
        )
        // 模拟已收 7（收货链路由用例 1 覆盖，这里直接构造已收态聚焦退货并发）
        val po = purchaseOrderService.findByCode("PO-2")!!
        po.items[0].receivedQuantity = 7
        receiveOrderRepository.save(
            ReceiveOrder().apply {
                receiveOrderCode = "RO-BASE"
                supplierCode = "SUP-1"
                warehouseCode = "WH-1"
                status = ReceiveOrderStatus.CONFIRMED
                items = mutableListOf(
                    ReceiveOrderItem("PO-2", "SKU-1", 7),
                )
            },
        )
        stubOutboundOk()

        createReturn("PR-1", "PO-2", "SKU-1", 5)
        createReturn("PR-2", "PO-2", "SKU-1", 5)
        createReturn("PR-3", "PO-2", "SKU-1", 2)
        listOf("PR-1", "PR-2", "PR-3").forEach { purchaseReturnService.submit(it) }

        purchaseReturnService.confirm("PR-1")

        // 已退 5、可退余 2：PR-2（5 件）任何时点校验都必然超退被拒；PR-3（2 件）是唯一成功者
        val outcomes = runConcurrently(
            listOf(
                { purchaseReturnService.confirm("PR-2") },
                { purchaseReturnService.confirm("PR-3") },
            ),
        )

        val overQty = outcomes.filterIsInstance<BusinessException>()
            .filter { it.code == BusinessException.RECEIVE_QTY_EXCEED }
        assertThat(overQty).hasSize(1)
        assertThat(outcomes.count { it == null }).isEqualTo(1)

        val returned = purchaseReturnRepository.findAll()
            .filter { it.purchaseOrderCode == "PO-2" && it.status == PurchaseReturnStatus.RETURNED }
            .flatMap { it.items }
            .sumOf { it.quantity }
        assertThat(returned).isEqualTo(7)
        assertThat(purchaseReturnRepository.findByCode("PR-2")!!.status).isEqualTo(PurchaseReturnStatus.SUBMITTED)
        assertThat(purchaseReturnRepository.findByCode("PR-3")!!.status).isEqualTo(PurchaseReturnStatus.RETURNED)
    }

    @Test
    @DisplayName("收货单重复确认幂等：第二次被状态机拒绝，入库联动与应付事件不重复发生")
    fun shouldConfirmReceiveOrderOnlyOnce() {
        givenShippedPo("PO-3", "SKU-3", 5)
        stubInboundOk("IB-RO-9")
        createRo("RO-9", "PO-3", "SKU-3", 5)

        receiveOrderService.confirm("RO-9")

        val e = assertThrows<BusinessException> { receiveOrderService.confirm("RO-9") }
        assertEquals(BusinessException.PO_STATUS_INVALID, e.code)

        val po = purchaseOrderService.findByCode("PO-3")!!
        assertThat(po.items[0].receivedQuantity).isEqualTo(5)
        // 库存服务只被调用一次——重复确认不会二次入库
        verify(inventoryFeignClient, times(1)).createInboundOrder(anyInboundRequest())
        verify(inventoryFeignClient, times(1)).confirmInboundOrder("IB-RO-9")
        // 应付结算事件只发布一次
        assertThat(eventPublisher.events.filterIsInstance<PurchaseInboundSettlementRequested>()).hasSize(1)
    }

    @Test
    @DisplayName("退货单重复确认幂等：第二次被状态机拒绝，出库联动只发生一次")
    fun shouldConfirmReturnOrderOnlyOnce() {
        stubSkus("SKU-4")
        purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = "PO-4",
                supplierCode = "SUP-1",
                items = listOf(PurchaseOrderItemRequest("SKU-4", 4, BigDecimal("10.00"))),
            ),
        )
        val po = purchaseOrderService.findByCode("PO-4")!!
        po.items[0].receivedQuantity = 4
        receiveOrderRepository.save(
            ReceiveOrder().apply {
                receiveOrderCode = "RO-BASE-4"
                supplierCode = "SUP-1"
                warehouseCode = "WH-1"
                status = ReceiveOrderStatus.CONFIRMED
                items = mutableListOf(
                    ReceiveOrderItem("PO-4", "SKU-4", 4),
                )
            },
        )
        stubOutboundOk()

        createReturn("PR-9", "PO-4", "SKU-4", 4)
        purchaseReturnService.submit("PR-9")
        purchaseReturnService.confirm("PR-9")

        val e = assertThrows<BusinessException> { purchaseReturnService.confirm("PR-9") }
        assertEquals(BusinessException.PO_STATUS_INVALID, e.code)

        assertThat(purchaseReturnRepository.findByCode("PR-9")!!.status).isEqualTo(PurchaseReturnStatus.RETURNED)
        verify(inventoryFeignClient, times(1)).createOutboundOrder(anyOutboundRequest())
        verify(inventoryFeignClient, times(1)).confirmOutboundOrder("OB-PR-PR-9")
    }
}
