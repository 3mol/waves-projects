package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.TransferFulfillmentCreated
import cc.miaooo.waves.common.event.TransferFulfillmentTransported
import cc.miaooo.waves.common.event.TransferOrderCancelled
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentClientResponse
import cc.miaooo.waves.transfer.consumer.TransferDomainEventConsumer
import cc.miaooo.waves.transfer.consumer.TransferEventCommandExecutor
import cc.miaooo.waves.transfer.dto.AddFulfillmentBoxRequest
import cc.miaooo.waves.transfer.dto.CreateFulfillmentRequest
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.DispatchFulfillmentRequest
import cc.miaooo.waves.transfer.dto.TransferItemRequest
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.QuotaLineInput
import cc.miaooo.waves.transfer.entity.TransferPlan
import cc.miaooo.waves.transfer.repository.InMemoryTransferFulfillmentRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferOrderRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferPlanRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

internal class ChainPublisher : EventPublisher {
    val events = mutableListOf<DomainEvent<*, *>>()
    var transferCompletedCount = 0
    override fun publish(event: DomainEvent<*, *>) {
        events += event
        if (event is cc.miaooo.waves.common.event.TransferCompleted) transferCompletedCount++
    }
}

private fun dummyOutbound() = CreateOutboundOrderRequest(
    outboundOrderCode = "DUMMY", warehouseCode = "W", sourceType = "TRANSFER", sourceCode = "S", items = emptyList(),
)

private fun dummyMps() = CreateMultiPackageShipmentRequest(
    shipmentCode = "DUMMY", boxes = emptyList(), destinationWarehouseCode = "W", channelCode = "C",
    destinationCountry = "", destinationZone = "",
)

/**
 * 履约聚合 + 自域事件链（消费器直调，无 Kafka）端到端单测：
 * 创建/并入 → 下发 → 装箱（混装）→ 交运（归集分配）→ 签收 → 调拨单 COMPLETED。
 */
@ExtendWith(MockitoExtension::class)
class TransferFulfillmentServiceTest {

    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient
    @Mock private lateinit var logisticsFeignClient: LogisticsFeignClient

    private lateinit var orderRepo: InMemoryTransferOrderRepository
    private lateinit var planRepo: InMemoryTransferPlanRepository
    private lateinit var fulfillmentRepo: InMemoryTransferFulfillmentRepository
    private lateinit var publisher: ChainPublisher
    private lateinit var orderService: TransferOrderService
    private lateinit var fulfillmentService: TransferFulfillmentService
    private lateinit var consumer: TransferDomainEventConsumer

    @BeforeEach
    fun setUp() {
        orderRepo = InMemoryTransferOrderRepository()
        planRepo = InMemoryTransferPlanRepository()
        fulfillmentRepo = InMemoryTransferFulfillmentRepository()
        publisher = ChainPublisher()
        val locks = AggregateLockRegistry()
        orderService = TransferOrderService(
            orderRepo, planRepo,
            PlanQuotaGuard(QuotaFlowActiveOccupation(orderRepo)),
            locks, inventoryFeignClient, publisher,
        )
        fulfillmentService = TransferFulfillmentService(
            fulfillmentRepo, orderRepo, locks, inventoryFeignClient, logisticsFeignClient, publisher,
        )
        val commandExecutor = TransferEventCommandExecutor(planRepo, orderRepo, fulfillmentRepo, inventoryFeignClient, publisher)
        consumer = TransferDomainEventConsumer(orderRepo, locks, commandExecutor)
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

    private fun stubOutboundConfirmPartial() {
        `when`(
            inventoryFeignClient.confirmPartialOutboundOrder(
                anyString(),
                any(ConfirmPartialRequest::class.java) ?: ConfirmPartialRequest(emptyList()),
            )
        ).thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    private fun stubInboundCreate() {
        `when`(inventoryFeignClient.createInboundOrder(any() ?: dummyInboundRequest()))
            .thenReturn(ResponseDto.success(cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse()))
    }

    private fun dummyInboundRequest() = cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest(
        inboundOrderCode = "DUMMY", warehouseCode = "W", sourceType = "TRANSFER", sourceCode = "S", items = emptyList(),
    )

    private fun stubMps(shipmentCode: String) {
        `when`(logisticsFeignClient.createMultiPackageShipment(any(CreateMultiPackageShipmentRequest::class.java) ?: dummyMps()))
            .thenReturn(ResponseDto.success(MultiPackageShipmentClientResponse(shipmentCode = shipmentCode, trackingNo = "T-1")))
    }

    private fun confirmedOrder(code: String, planCode: String, sku: String, qty: Int) {
        val plan = planRepo.findByCode(planCode) ?: TransferPlan.create(planCode, null).also { p ->
            p.importQuotaBatch("IMP-$planCode", listOf(QuotaLineInput("WH-B", sku, qty)), Operator())
            p.submit(Operator())
            planRepo.save(p)
        }
        check(plan.status == cc.miaooo.waves.common.enum.TransferPlanStatus.SUBMITTED)
        stubWarehouseExists()
        orderService.create(
            CreateTransferOrderRequest(
                transferOrderCode = code, transferPlanCode = planCode,
                fromWarehouseCode = "WH-A", toWarehouseCode = "WH-B",
                items = listOf(TransferItemRequest(sku, qty)),
            )
        )
        stubOutboundCreate()
        orderService.confirm(code)
    }

    /** 模拟事件链落地：调拨单消费器逐事件回放（真实环境经 Kafka at-least-once 投递） */
    private fun drainEventsToOrders() {
        val events = publisher.events.toList()
        publisher.events.clear()
        events.forEach { event ->
            when (event) {
                is cc.miaooo.waves.common.event.TransferFulfillmentCreated -> consumer.onFulfillmentCreated(event)
                is cc.miaooo.waves.common.event.TransferFulfillmentMemberAdded -> consumer.onFulfillmentMemberAdded(event)
                is cc.miaooo.waves.common.event.TransferFulfillmentDispatched -> consumer.onFulfillmentDispatched(event)
                is cc.miaooo.waves.common.event.TransferFulfillmentPacked -> consumer.onFulfillmentPacked(event)
                is cc.miaooo.waves.common.event.TransferFulfillmentTransported -> consumer.onFulfillmentTransported(event)
                is cc.miaooo.waves.common.event.TransferFulfillmentDelivered -> consumer.onFulfillmentDelivered(event)
                is cc.miaooo.waves.common.event.TransferFulfillmentCancelled -> consumer.onFulfillmentCancelled(event)
                is TransferOrderCancelled -> consumer.onOrderCancelled(event)
                else -> Unit
            }
        }
    }

    @Test
    fun `全链路-创建下发装箱交运签收-调拨单 COMPLETED`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 10)
        drainEventsToOrders() // TransferOrderConfirmed → 计划（直调消费者不处理，跳过）

        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders() // Created → TO-1 挂接
        assertEquals("CONFIRMED", orderService.getByCode("TO-1").status.name)
        assertEquals("TF-1", orderService.getByCode("TO-1").fulfillmentCode)

        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()
        assertEquals("WAREHOUSE_PROCESSING", orderService.getByCode("TO-1").status.name)

        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 4))))
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-2", listOf(SkuQty("SKU-1", 6))))
        fulfillmentService.completePacking("TF-1")
        drainEventsToOrders()
        assertEquals("WAIT_TRANSPORT", orderService.getByCode("TO-1").status.name)

        stubInboundCreate()
        stubOutboundConfirmPartial()
        stubMps("MPS-1")
        val dispatch = fulfillmentService.dispatch("TF-1", DispatchFulfillmentRequest(listOf("BOX-1", "BOX-2"), "DHL"))
        assertEquals("MPS-1", dispatch.shipmentCode)
        val transportedEvents = publisher.events.filterIsInstance<TransferFulfillmentTransported>()
        drainEventsToOrders()
        val order = orderService.getByCode("TO-1")
        assertEquals("IN_TRANSIT", order.status.name)
        assertEquals(10, order.items.single().dispatchedQuantity)
        verify(inventoryFeignClient, times(1))
            .confirmPartialOutboundOrder(
                "OB-TO-TO-1",
                ConfirmPartialRequest(listOf(SkuQty("SKU-1", 10)), shipmentCode = "MPS-1", destinationWarehouseCode = "WH-B"),
            )

        // 幂等重投 TransferFulfillmentTransported：不重复扣减出库单
        transportedEvents.forEach { consumer.onFulfillmentTransported(it) }
        verify(inventoryFeignClient, times(1))
            .confirmPartialOutboundOrder(
                "OB-TO-TO-1",
                ConfirmPartialRequest(listOf(SkuQty("SKU-1", 10)), shipmentCode = "MPS-1", destinationWarehouseCode = "WH-B"),
            )

        // ShipmentCompleted → 履约 applyBoxesDelivered → Delivered → 调拨单 COMPLETED
        fulfillmentService.applyShipmentCompleted(listOf("BOX-1", "BOX-2"))
        drainEventsToOrders()
        val completed = orderService.getByCode("TO-1")
        assertEquals("COMPLETED", completed.status.name)
        assertEquals(10, completed.items.single().deliveredQuantity)
        assertEquals(1, publisher.transferCompletedCount)
        assertEquals("COMPLETED", fulfillmentService.getByCode("TF-1").status)
    }

    @Test
    fun `已挂接他单的成员创建履约被拦截 5033`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders()
        val e = assertThrows<BusinessException> {
            fulfillmentService.create(CreateFulfillmentRequest("TF-2", listOf("TO-1")))
        }
        assertEquals(BusinessException.ORDER_ALREADY_IN_FULFILLMENT, e.code)
    }

    @Test
    fun `成员目的仓不一致创建拒绝 5032（聚合守卫）`() {
        val snapshots = listOf(
            cc.miaooo.waves.transfer.entity.OrderSnapshot("TO-1", "WH-B", emptyList()),
            cc.miaooo.waves.transfer.entity.OrderSnapshot("TO-2", "WH-C", emptyList()),
        )
        val e = assertThrows<BusinessException> {
            cc.miaooo.waves.transfer.entity.TransferFulfillment.createFrom(snapshots, "TF-1", null, Operator())
        }
        assertEquals(BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION, e.code)
    }

    @Test
    fun `成员单非 CONFIRMED 拒绝创建`() {
        stubWarehouseExists()
        orderService.create(
            CreateTransferOrderRequest(
                "TO-1", "TP-1", "WH-A", "WH-B",
                listOf(TransferItemRequest("SKU-1", 5)),
            )
        )
        val e = assertThrows<BusinessException> {
            fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        }
        assertEquals(BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION, e.code)
    }

    @Test
    fun `混装归集分配-提示优先与 FIFO-跨 SKU 跨单`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 6)
        confirmedOrder("TO-2", "TP-2", "SKU-1", 4)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1", "TO-2")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()
        // 混箱 8 个 SKU-1（超 TO-1 余量 6）：提示 TO-1 分 6，其余 FIFO 到 TO-2（余量 4 ≥ 2）
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 8)), packForOrderCode = "TO-1"))
        fulfillmentService.completePacking("TF-1")
        drainEventsToOrders()
        stubInboundCreate()
        stubOutboundConfirmPartial()
        stubMps("MPS-1")
        fulfillmentService.dispatch("TF-1", DispatchFulfillmentRequest(listOf("BOX-1"), "DHL"))
        drainEventsToOrders()
        val o1 = orderService.getByCode("TO-1")
        val o2 = orderService.getByCode("TO-2")
        assertEquals(6, o1.items.single().dispatchedQuantity)
        assertEquals(2, o2.items.single().dispatchedQuantity)
        assertEquals("IN_TRANSIT", o1.status.name)
        verify(inventoryFeignClient)
            .confirmPartialOutboundOrder(
                "OB-TO-TO-1",
                ConfirmPartialRequest(listOf(SkuQty("SKU-1", 6)), shipmentCode = "MPS-1", destinationWarehouseCode = "WH-B"),
            )
        verify(inventoryFeignClient)
            .confirmPartialOutboundOrder(
                "OB-TO-TO-2",
                ConfirmPartialRequest(listOf(SkuQty("SKU-1", 2)), shipmentCode = "MPS-1", destinationWarehouseCode = "WH-B"),
            )
    }

    @Test
    fun `装箱超过池级余量拒绝 5034 与非成员 SKU 拒绝 5035`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()
        val exceed = assertThrows<BusinessException> {
            fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 6))))
        }
        assertEquals(BusinessException.BOX_QTY_EXCEED, exceed.code)
        val wrongSku = assertThrows<BusinessException> {
            fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-2", listOf(SkuQty("SKU-X", 1))))
        }
        assertEquals(BusinessException.BOX_SKU_NOT_IN_MEMBER_ORDERS, wrongSku.code)
    }

    @Test
    fun `交运前并入成员-幂等-WAIT_TRANSPORT 回退重装`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        confirmedOrder("TO-2", "TP-2", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 5))))
        fulfillmentService.completePacking("TF-1")
        drainEventsToOrders()
        assertEquals("WAIT_TRANSPORT", fulfillmentService.getByCode("TF-1").status)

        fulfillmentService.addMember("TF-1", "TO-2")
        drainEventsToOrders()
        assertEquals("WAREHOUSE_PROCESSING", fulfillmentService.getByCode("TF-1").status) // 回退重装
        assertEquals("TF-1", orderService.getByCode("TO-2").fulfillmentCode)

        // 重复并入幂等
        fulfillmentService.addMember("TF-1", "TO-2")
        assertEquals(2, fulfillmentService.getByCode("TF-1").memberOrderCodes.size)
    }

    @Test
    fun `箱号跨履约全局唯一 5019`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        confirmedOrder("TO-2", "TP-2", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        fulfillmentService.create(CreateFulfillmentRequest("TF-2", listOf("TO-2")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        fulfillmentService.dispatchToWarehouse("TF-2")
        drainEventsToOrders()
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-DUP", listOf(SkuQty("SKU-1", 1))))
        val e = assertThrows<BusinessException> {
            fulfillmentService.addBox("TF-2", AddFulfillmentBoxRequest("BOX-DUP", listOf(SkuQty("SKU-1", 1))))
        }
        assertEquals(BusinessException.BOX_CODE_DUPLICATE, e.code)
    }

    @Test
    fun `分批交运-首批 DISPATCHING-末批 IN_TRANSIT-渠道不一致拒绝`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 10)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 4))))
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-2", listOf(SkuQty("SKU-1", 6))))
        fulfillmentService.completePacking("TF-1")
        drainEventsToOrders()
        stubInboundCreate()
        stubOutboundConfirmPartial()
        stubMps("MPS-1")
        fulfillmentService.dispatch("TF-1", DispatchFulfillmentRequest(listOf("BOX-1"), "DHL"))
        drainEventsToOrders()
        assertEquals("DISPATCHING", fulfillmentService.getByCode("TF-1").status)
        assertEquals("DISPATCHING", orderService.getByCode("TO-1").status.name)
        assertEquals(4, orderService.getByCode("TO-1").items.single().dispatchedQuantity)

        val channelMismatch = assertThrows<BusinessException> {
            fulfillmentService.dispatch("TF-1", DispatchFulfillmentRequest(listOf("BOX-2"), "UPS"))
        }
        assertEquals(BusinessException.TRANSFER_STATUS_INVALID, channelMismatch.code)

        stubMps("MPS-2")
        fulfillmentService.dispatch("TF-1", DispatchFulfillmentRequest(listOf("BOX-2"), "DHL"))
        drainEventsToOrders()
        assertEquals("IN_TRANSIT", fulfillmentService.getByCode("TF-1").status)
        assertEquals(10, orderService.getByCode("TO-1").items.single().dispatchedQuantity)
        verify(inventoryFeignClient)
            .confirmPartialOutboundOrder(
                "OB-TO-TO-1",
                ConfirmPartialRequest(listOf(SkuQty("SKU-1", 4)), shipmentCode = "MPS-1", destinationWarehouseCode = "WH-B"),
            )
        verify(inventoryFeignClient)
            .confirmPartialOutboundOrder(
                "OB-TO-TO-1",
                ConfirmPartialRequest(listOf(SkuQty("SKU-1", 6)), shipmentCode = "MPS-2", destinationWarehouseCode = "WH-B"),
            )
    }

    @Test
    fun `成员单整单取消-级联取消履约-未取消成员回退 CONFIRMED 可重组`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        confirmedOrder("TO-2", "TP-2", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1", "TO-2")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()

        `when`(inventoryFeignClient.cancelOutboundOrder(org.mockito.ArgumentMatchers.anyString()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        orderService.cancel("TO-1", null)
        drainEventsToOrders() // OrderCancelled → evaluateCancellation：仍有 TO-2 → 不级联
        assertEquals("WAREHOUSE_PROCESSING", fulfillmentService.getByCode("TF-1").status)

        orderService.cancel("TO-2", null)
        drainEventsToOrders() // 全员取消 → 履约级联 CANCELLED
        assertEquals("CANCELLED", fulfillmentService.getByCode("TF-1").status)
    }

    @Test
    fun `人工取消履约-成员回退 CONFIRMED-可重新组履约`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()

        fulfillmentService.cancel("TF-1")
        drainEventsToOrders() // FulfillmentCancelled → 成员回退 CONFIRMED
        val order = orderService.getByCode("TO-1")
        assertEquals("CONFIRMED", order.status.name)
        assertEquals(null, order.fulfillmentCode)
        // 可重新组履约
        fulfillmentService.create(CreateFulfillmentRequest("TF-2", listOf("TO-1")))
        assertEquals("PENDING", fulfillmentService.getByCode("TF-2").status)
    }

    @Test
    fun `ShipmentCompleted 重投箱签收幂等-数量不重复累计`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 5))))
        fulfillmentService.completePacking("TF-1")
        drainEventsToOrders()
        stubInboundCreate()
        stubOutboundConfirmPartial()
        stubMps("MPS-1")
        fulfillmentService.dispatch("TF-1", DispatchFulfillmentRequest(listOf("BOX-1"), "DHL"))
        drainEventsToOrders()

        repeat(2) {
            fulfillmentService.applyShipmentCompleted(listOf("BOX-1"))
            drainEventsToOrders()
        }
        val completed = orderService.getByCode("TO-1")
        assertEquals("COMPLETED", completed.status.name)
        assertEquals(5, completed.items.single().deliveredQuantity)
        assertEquals(1, publisher.transferCompletedCount)
    }

    @Test
    fun `装箱称重-交运 MPS 汇总已称重箱`() {
        confirmedOrder("TO-1", "TP-1", "SKU-1", 5)
        drainEventsToOrders()
        fulfillmentService.create(CreateFulfillmentRequest("TF-1", listOf("TO-1")))
        drainEventsToOrders()
        fulfillmentService.dispatchToWarehouse("TF-1")
        drainEventsToOrders()
        fulfillmentService.addBox("TF-1", AddFulfillmentBoxRequest("BOX-1", listOf(SkuQty("SKU-1", 5))))
        fulfillmentService.measureBox(
            "TF-1", "BOX-1",
            cc.miaooo.waves.transfer.dto.MeasureBoxRequest(weight = BigDecimal("1.5")),
        )
        fulfillmentService.completePacking("TF-1")
        drainEventsToOrders()
        stubInboundCreate()
        stubOutboundConfirmPartial()
        val captor = org.mockito.ArgumentCaptor.forClass(CreateMultiPackageShipmentRequest::class.java)
        `when`(logisticsFeignClient.createMultiPackageShipment(any(CreateMultiPackageShipmentRequest::class.java) ?: dummyMps()))
            .thenReturn(ResponseDto.success(MultiPackageShipmentClientResponse(shipmentCode = "MPS-1", trackingNo = "T")))
        fulfillmentService.dispatch("TF-1", DispatchFulfillmentRequest(listOf("BOX-1"), "DHL"))
        org.mockito.Mockito.verify(logisticsFeignClient).createMultiPackageShipment(captor.capture() ?: dummyMps())
        assertEquals(0, BigDecimal("1.5").compareTo(captor.value.weight))
        drainEventsToOrders()
        assertTrue(orderService.getByCode("TO-1").status.name in setOf("IN_TRANSIT"))
    }
}
