package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferOrderCancelled
import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentClientResponse
import cc.miaooo.waves.transfer.dto.AddBoxRequest
import cc.miaooo.waves.transfer.dto.CancelItemsRequest
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.DispatchRequest
import cc.miaooo.waves.transfer.dto.TransferItemRequest
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.QuotaFlowKind
import cc.miaooo.waves.transfer.entity.QuotaLineInput
import cc.miaooo.waves.transfer.entity.TransferPlan
import cc.miaooo.waves.transfer.repository.InMemoryBoxRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferOrderRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferPlanRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

internal class OrderRecordingPublisher : EventPublisher {
    val events = mutableListOf<DomainEvent<*, *>>()
    override fun publish(event: DomainEvent<*, *>) {
        events += event
    }
}

private fun <T> callable(block: () -> T): Callable<T> = Callable { block() }

private fun dummyOutbound() = CreateOutboundOrderRequest(
    outboundOrderCode = "DUMMY", warehouseCode = "W", sourceType = "TRANSFER", sourceCode = "S", items = emptyList(),
)

private fun dummyConfirmPartial() = cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest(emptyList())

private fun dummyInbound() = cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest(
    inboundOrderCode = "DUMMY", warehouseCode = "W", sourceType = "TRANSFER", sourceCode = "S", items = emptyList(),
)

private fun dummyMps() = CreateMultiPackageShipmentRequest(
    shipmentCode = "DUMMY", boxes = emptyList(), destinationWarehouseCode = "W", channelCode = "C", destinationCountry = "", destinationZone = "",
)

@ExtendWith(MockitoExtension::class)
class TransferOrderServiceTest {

    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient
    @Mock private lateinit var logisticsFeignClient: LogisticsFeignClient

    private lateinit var orderRepo: InMemoryTransferOrderRepository
    private lateinit var planRepo: InMemoryTransferPlanRepository
    private lateinit var boxService: BoxService
    private lateinit var publisher: OrderRecordingPublisher
    private lateinit var service: TransferOrderService

    @BeforeEach
    fun setUp() {
        orderRepo = InMemoryTransferOrderRepository()
        planRepo = InMemoryTransferPlanRepository()
        boxService = BoxService(InMemoryBoxRepository())
        publisher = OrderRecordingPublisher()
        service = TransferOrderService(
            orderRepo, planRepo, boxService,
            PlanQuotaGuard(QuotaFlowActiveOccupation(orderRepo)),
            AggregateLockRegistry(), inventoryFeignClient, logisticsFeignClient, publisher,
        )
    }

    // —— helpers ——

    private fun submittedPlan(planCode: String = "TP-1", qty: Int = 10, wh: String = "WH-B", sku: String = "SKU-1") {
        val plan = TransferPlan.create(planCode, null)
        plan.importQuotaBatch("IMP-$planCode", listOf(QuotaLineInput(wh, sku, qty)), Operator())
        plan.submit(Operator())
        planRepo.save(plan)
    }

    private fun stubWarehouseExists() {
        `when`(inventoryFeignClient.getWarehouseByCode("WH-A"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-A")))
        `when`(inventoryFeignClient.getWarehouseByCode("WH-B"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-B")))
    }

    private fun stubOutboundCreate() {
        `when`(inventoryFeignClient.createOutboundOrder(any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    private fun stubDispatchFlow() {
        `when`(inventoryFeignClient.confirmPartialOutboundOrder(org.mockito.ArgumentMatchers.anyString(), any() ?: dummyConfirmPartial()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.createInboundOrder(any() ?: dummyInbound()))
            .thenReturn(ResponseDto.success(cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse()))
        `when`(logisticsFeignClient.createMultiPackageShipment(any(CreateMultiPackageShipmentRequest::class.java) ?: dummyMps()))
            .thenReturn(ResponseDto.success(MultiPackageShipmentClientResponse(shipmentCode = "MPS-1", trackingNo = "T-1")))
    }

    private fun createOrder(code: String, planCode: String? = "TP-1", sku: String = "SKU-1", qty: Int = 10) {
        stubWarehouseExists()
        service.create(
            CreateTransferOrderRequest(
                transferOrderCode = code,
                transferPlanCode = planCode,
                fromWarehouseCode = "WH-A",
                toWarehouseCode = "WH-B",
                items = listOf(TransferItemRequest(sku, qty)),
            )
        )
    }

    // —— confirm：计划额度 ——

    @Test
    fun `confirm 成功追加 OCCUPY 流水并发布事件`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()

        val response = service.confirm("TO-1")

        assertEquals("CONFIRMED", response.status.name)
        assertEquals("OB-TO-TO-1", response.outboundOrderCode)
        val order = orderRepo.findByCode("TO-1")!!
        assertEquals(1, order.quotaFlows.count { it.kind == QuotaFlowKind.OCCUPY })
        assertEquals(10, order.quotaFlows.single { it.kind == QuotaFlowKind.OCCUPY }.qty)
        assertEquals(1, publisher.events.count { it is TransferOrderConfirmed })
    }

    @Test
    fun `confirm 未关联计划被拒绝且不建出库单`() {
        createOrder("TO-1", planCode = null)
        val e = assertThrows<BusinessException> { service.confirm("TO-1") }
        assertEquals(BusinessException.TRANSFER_PLAN_QUOTA_INSUFFICIENT, e.code)
        verify(inventoryFeignClient, never()).createOutboundOrder(any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound())
        assertEquals("DRAFT", service.getByCode("TO-1").status.name)
    }

    @Test
    fun `confirm 计划额度不足被拒绝且不留任何流水`() {
        submittedPlan(qty = 5)
        createOrder("TO-1")
        val e = assertThrows<BusinessException> { service.confirm("TO-1") }
        assertEquals(BusinessException.TRANSFER_PLAN_QUOTA_INSUFFICIENT, e.code)
        val order = orderRepo.findByCode("TO-1")!!
        assertTrue(order.quotaFlows.isEmpty())
        assertEquals("DRAFT", order.status.name)
        verify(inventoryFeignClient, never()).createOutboundOrder(any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound())
    }

    @Test
    fun `两单并发确认同一计划不超占`() {
        submittedPlan(qty = 10)
        createOrder("TO-1")
        createOrder("TO-2")
        stubOutboundCreate()

        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val results = (1..2).map { n ->
            pool.submit(callable {
                start.await()
                runCatching { service.confirm("TO-$n") }
            })
        }
        start.countDown()
        val outcomes = results.map { it.get() }
        pool.shutdown()

        val successes = outcomes.count { it.isSuccess }
        val failures = outcomes.filter { it.isFailure }.map { (it.exceptionOrNull() as BusinessException).code }
        assertEquals(1, successes)
        assertEquals(listOf(BusinessException.TRANSFER_PLAN_QUOTA_INSUFFICIENT), failures)
        assertEquals(10, orderRepo.sumActiveOccupationByPlan("TP-1").values.sum())
    }

    // —— cancel / cancelItems ——

    @Test
    fun `整单取消释放出库单与额度并发布取消事件`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")
        `when`(inventoryFeignClient.cancelOutboundOrder("OB-TO-TO-1"))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))

        val response = service.cancel("TO-1", null)

        assertEquals("CANCELLED", response.status.name)
        verify(inventoryFeignClient).cancelOutboundOrder("OB-TO-TO-1")
        assertEquals(0, orderRepo.sumActiveOccupationByPlan("TP-1").values.sum())
        assertEquals(1, publisher.events.count { it is TransferOrderCancelled })
    }

    @Test
    fun `取消出库单遇 5013 视为成功继续取消`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")
        `when`(inventoryFeignClient.cancelOutboundOrder("OB-TO-TO-1"))
            .thenThrow(BusinessException(BusinessException.OB_STATUS_INVALID, "出库单已取消"))

        assertEquals("CANCELLED", service.cancel("TO-1", null).status.name)
    }

    @Test
    fun `部分取消减占用打标签并重建出库单`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")
        `when`(inventoryFeignClient.cancelOutboundOrder("OB-TO-TO-1"))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))

        val response = service.cancelItems("TO-1", CancelItemsRequest(listOf(SkuQty("SKU-1", 4)), "客户减量"))

        assertEquals("CONFIRMED", response.status.name)
        val item = response.items.single()
        assertEquals(6, item.quantity - item.cancelledQuantity)
        assertTrue(response.labels.contains("PARTIAL_CANCELLED"))
        assertEquals(6, orderRepo.sumActiveOccupationByPlan("TP-1").values.sum())
        verify(inventoryFeignClient).cancelOutboundOrder("OB-TO-TO-1")
        val captor = org.mockito.ArgumentCaptor.forClass(CreateOutboundOrderRequest::class.java)
        verify(inventoryFeignClient, times(2)).createOutboundOrder(captor.capture() ?: dummyOutbound())
        val rebuild = captor.allValues.last()
        assertEquals("OB-TO-TO-1-R1", rebuild.outboundOrderCode)
        assertEquals(6, rebuild.items.single().quantity)
    }

    @Test
    fun `部分取消越界被拒绝 5036`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")

        val e = assertThrows<BusinessException> {
            service.cancelItems("TO-1", CancelItemsRequest(listOf(SkuQty("SKU-1", 11)), "越界"))
        }
        assertEquals(BusinessException.TRANSFER_CANCEL_QTY_EXCEED, e.code)
        assertEquals("CONFIRMED", service.getByCode("TO-1").status.name)
    }

    @Test
    fun `部分取消清零且未交运转整单取消`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")
        `when`(inventoryFeignClient.cancelOutboundOrder(org.mockito.ArgumentMatchers.anyString()) ?: "")
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))

        val response = service.cancelItems("TO-1", CancelItemsRequest(listOf(SkuQty("SKU-1", 10)), "全部退掉"))

        assertEquals("CANCELLED", response.status.name)
        assertEquals(0, orderRepo.sumActiveOccupationByPlan("TP-1").values.sum())
        assertEquals(1, publisher.events.count { it is TransferOrderCancelled })
    }

    // —— 旧交运/签收链路（applyDispatched / applyDelivered） ——

    @Test
    fun `交运与分批签收 全部签收后发布 TransferCompleted 恰好一次`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")
        service.addBox("TO-1", AddBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 4))))
        service.addBox("TO-1", AddBoxRequest("BOX-2", listOf(SkuQty("SKU-1", 6))))
        stubDispatchFlow()

        val dispatch = service.dispatch(DispatchRequest(listOf("BOX-1", "BOX-2"), "DHL", weight = BigDecimal("1.0")))
        assertEquals("MPS-1", dispatch.shipmentCode)
        assertEquals("IN_TRANSIT", service.getByCode("TO-1").status.name)
        assertEquals(0, publisher.events.count { it is TransferCompleted })

        // ShipmentCompleted 事件粒度：全部箱签收后一次性回写（此前 IN_TRANSIT、无事件）
        assertEquals("IN_TRANSIT", service.getByCode("TO-1").status.name)
        assertEquals(0, publisher.events.count { it is TransferCompleted })
        val box1 = boxService.markDelivered("BOX-1")
        val box2 = boxService.markDelivered("BOX-2")
        service.applyShipmentDelivered(dispatch.shipmentCode, mapOf("TO-1" to listOf(box1, box2)))
        val response = service.getByCode("TO-1")
        assertEquals("COMPLETED", response.status.name)
        assertEquals(10, response.items.single().deliveredQuantity)
        assertEquals(1, publisher.events.count { it is TransferCompleted })
    }

    @Test
    fun `同一 shipment 重投不重复累计数量与事件`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")
        service.addBox("TO-1", AddBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 10))))
        stubDispatchFlow()
        val dispatch = service.dispatch(DispatchRequest(listOf("BOX-1"), "DHL"))

        repeat(2) {
            val box = boxService.markDelivered("BOX-1")
            service.applyShipmentDelivered(dispatch.shipmentCode, mapOf("TO-1" to listOf(box)))
        }
        val response = service.getByCode("TO-1")
        assertEquals("COMPLETED", response.status.name)
        assertEquals(10, response.items.single().deliveredQuantity)
        assertEquals(1, publisher.events.count { it is TransferCompleted })
    }

    @Test
    fun `INV-T8 已交运部分取消清零保持 DISPATCHING 整单取消被拒`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")
        service.addBox("TO-1", AddBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 4))))
        service.addBox("TO-1", AddBoxRequest("BOX-2", listOf(SkuQty("SKU-1", 6))))
        stubDispatchFlow()
        // 只交运 BOX-1（4/10）→ 仍有未交运余量，DISPATCHING
        service.dispatch(DispatchRequest(listOf("BOX-1"), "DHL"))

        // 有交运量：整单取消被拒
        val e = assertThrows<BusinessException> { service.cancel("TO-1", null) }
        assertEquals(BusinessException.TRANSFER_STATUS_INVALID, e.code)

        // 余量 6 全部部分取消：清零但 dispatched>0 → 保持 DISPATCHING（终态二分 INV-T8）
        val response = service.cancelItems("TO-1", CancelItemsRequest(listOf(SkuQty("SKU-1", 6)), "余量退掉"))
        assertEquals("DISPATCHING", response.status.name)
        // 占用 = planned − cancelled = 4（在途部分仍占用；INV-T6 投影恒等式）
        assertEquals(4, orderRepo.sumActiveOccupationByPlan("TP-1").values.sum())

        // BOX-1 签收（BOX-2 未交运）→ 非 COMPLETED；守恒 dispatched = planned − cancelled
        val box = boxService.markDelivered("BOX-1")
        service.applyShipmentDelivered("MPS-1", mapOf("TO-1" to listOf(box)))
        val mid = service.getByCode("TO-1")
        assertEquals("DISPATCHING", mid.status.name)
        val item = mid.items.single()
        assertEquals(4, item.dispatchedQuantity)
        assertEquals(4, item.deliveredQuantity)
        assertEquals(6, item.cancelledQuantity)
    }

    @Test
    fun `流水查询返回审计闭环`() {
        submittedPlan()
        createOrder("TO-1")
        stubOutboundCreate()
        service.confirm("TO-1")

        val flows = service.getFlows("TO-1")
        assertThat(flows).extracting("kind").containsExactly("PLANNED")
        assertEquals("PLAN", flows.single().sourceRef)
    }
}
