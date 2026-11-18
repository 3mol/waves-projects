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
import cc.miaooo.waves.transfer.dto.CancelItemsRequest
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.TransferItemRequest
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.QuotaFlowKind
import cc.miaooo.waves.transfer.entity.QuotaLineInput
import cc.miaooo.waves.transfer.entity.TransferPlan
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


@ExtendWith(MockitoExtension::class)
class TransferOrderServiceTest {

    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient

    private lateinit var orderRepo: InMemoryTransferOrderRepository
    private lateinit var planRepo: InMemoryTransferPlanRepository
    private lateinit var publisher: OrderRecordingPublisher
    private lateinit var service: TransferOrderService

    @BeforeEach
    fun setUp() {
        orderRepo = InMemoryTransferOrderRepository()
        planRepo = InMemoryTransferPlanRepository()
        publisher = OrderRecordingPublisher()
        service = TransferOrderService(
            orderRepo, planRepo,
            PlanQuotaGuard(QuotaFlowActiveOccupation(orderRepo)),
            AggregateLockRegistry(), inventoryFeignClient, publisher,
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

}
