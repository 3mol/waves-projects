package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferFulfillmentDelivered
import cc.miaooo.waves.common.event.TransferFulfillmentDispatched
import cc.miaooo.waves.common.event.TransferFulfillmentOrderSnapshot
import cc.miaooo.waves.common.event.TransferFulfillmentPacked
import cc.miaooo.waves.common.event.TransferFulfillmentTransported
import cc.miaooo.waves.common.event.TransferFulfillmentCreated
import cc.miaooo.waves.common.event.TransferFulfillmentCreatedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentDeliveredPayload
import cc.miaooo.waves.common.event.TransferFulfillmentDispatchedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentPackedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentTransportedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.event.TransferOrderConfirmedPayload
import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.TransferItemRequest
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.QuotaLineInput
import cc.miaooo.waves.transfer.entity.TransferPlan
import cc.miaooo.waves.transfer.repository.InMemoryTransferFulfillmentRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferOrderRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferPlanRepository
import cc.miaooo.waves.transfer.service.AggregateLockRegistry
import cc.miaooo.waves.transfer.service.PlanQuotaGuard
import cc.miaooo.waves.transfer.service.QuotaFlowActiveOccupation
import cc.miaooo.waves.transfer.service.TransferOrderService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension

/** 手写 RecordingPublisher：记录提交后发布的领域事件（含聚合 registerEvent 的下发）。 */
internal class OrderRecordingEventPublisher : EventPublisher {
    val events = mutableListOf<DomainEvent<*, *>>()
    override fun publish(event: DomainEvent<*, *>) {
        events += event
    }
}

private fun dummyOutbound() = CreateOutboundOrderRequest(
    outboundOrderCode = "DUMMY", warehouseCode = "W", sourceType = "TRANSFER", sourceCode = "S", items = emptyList(),
)

private fun dummyConfirmPartial() = ConfirmPartialRequest(items = emptyList())

/**
 * #74 调拨域内事件乱序/重投幂等单测：真实组装三聚合仓储 + 命令执行器 + 消费器，
 * 验证重复消费（挂接/仓库作业/装箱幂等）、乱序到达（提前装箱、提前签收被守卫跳过）
 * 与终态保护（COMPLETED 后重复签收不再发 TransferCompleted、不再扣源仓库存）。
 */
@Tag("transfer")
@ExtendWith(MockitoExtension::class)
class TransferDomainEventConsumerIdempotencyTest {

    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient

    private lateinit var orderRepo: InMemoryTransferOrderRepository
    private lateinit var planRepo: InMemoryTransferPlanRepository
    private lateinit var publisher: OrderRecordingEventPublisher
    private lateinit var orderService: TransferOrderService
    private lateinit var consumer: TransferDomainEventConsumer

    @BeforeEach
    fun setUp() {
        orderRepo = InMemoryTransferOrderRepository()
        planRepo = InMemoryTransferPlanRepository()
        publisher = OrderRecordingEventPublisher()
        orderService = TransferOrderService(
            orderRepo, planRepo,
            PlanQuotaGuard(QuotaFlowActiveOccupation(orderRepo)),
            AggregateLockRegistry(), inventoryFeignClient, publisher,
        )
        val executor = TransferEventCommandExecutor(
            planRepo, orderRepo,
            InMemoryTransferFulfillmentRepository(),
            inventoryFeignClient, publisher,
        )
        consumer = TransferDomainEventConsumer(orderRepo, AggregateLockRegistry(), executor)
    }

    // ———— 搭建 ————

    private fun submittedPlan(planCode: String = "TP-1", qty: Int = 10) {
        val plan = TransferPlan.create(planCode, null)
        plan.importQuotaBatch("IMP-$planCode", listOf(QuotaLineInput("WH-B", "SKU-1", qty)), Operator())
        plan.submit(Operator())
        planRepo.save(plan)
    }

    private fun stubFeign() {
        `when`(inventoryFeignClient.getWarehouseByCode("WH-A"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-A")))
        `when`(inventoryFeignClient.getWarehouseByCode("WH-B"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-B")))
        `when`(inventoryFeignClient.createOutboundOrder(any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    /** 交运回写会触发源仓部分确认——严格桩下仅在实际到达 Transported 的用例中启用 */
    private fun stubConfirmPartial() {
        `when`(inventoryFeignClient.confirmPartialOutboundOrder(any(String::class.java) ?: "stub", any(ConfirmPartialRequest::class.java) ?: dummyConfirmPartial()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    private fun confirmedOrder(orderCode: String = "TO-1") {
        stubFeign()
        orderService.create(
            CreateTransferOrderRequest(
                transferOrderCode = orderCode,
                transferPlanCode = "TP-1",
                fromWarehouseCode = "WH-A",
                toWarehouseCode = "WH-B",
                items = listOf(TransferItemRequest("SKU-1", 10)),
            ),
        )
        orderService.confirm(orderCode)
    }

    private fun dispatchedEvent(fulfillmentCode: String) = TransferFulfillmentDispatched(
        aggregateId = fulfillmentCode,
        payload = TransferFulfillmentDispatchedPayload(fulfillmentCode = fulfillmentCode),
    )

    private fun packedEvent(fulfillmentCode: String) = TransferFulfillmentPacked(
        aggregateId = fulfillmentCode,
        payload = TransferFulfillmentPackedPayload(fulfillmentCode = fulfillmentCode, boxes = emptyList()),
    )

    private fun orderSnapshot(orderCode: String, allDispatched: Boolean = false, allDelivered: Boolean = false) =
        TransferFulfillmentOrderSnapshot(
            transferOrderCode = orderCode,
            items = listOf(TransferItemSnapshot("SKU-1", 10)),
            allDispatched = allDispatched,
            allDelivered = allDelivered,
        )

    private fun transportedEvent(shipmentCode: String, orderCode: String = "TO-1", allDispatched: Boolean = true) =
        TransferFulfillmentTransported(
            aggregateId = shipmentCode,
            payload = TransferFulfillmentTransportedPayload(
                fulfillmentCode = "TF-1",
                shipmentCode = shipmentCode,
                orders = listOf(orderSnapshot(orderCode, allDispatched = allDispatched)),
            ),
        )

    private fun deliveredEvent(shipmentCode: String, orderCode: String = "TO-1", allDelivered: Boolean = true) =
        TransferFulfillmentDelivered(
            aggregateId = shipmentCode,
            payload = TransferFulfillmentDeliveredPayload(
                fulfillmentCode = "TF-1",
                shipmentCode = shipmentCode,
                orders = listOf(orderSnapshot(orderCode, allDelivered = allDelivered)),
            ),
        )

    // ———— 用例 ————

    @Test
    @DisplayName("重复消费 Created/Dispatched/Packed：挂接与状态推进幂等，重复投递无副作用")
    fun shouldIgnoreDuplicatedCreatedDispatchedPackedEvents() {
        submittedPlan()
        confirmedOrder()
        val created = TransferFulfillmentCreated(
            aggregateId = "TF-1",
            payload = TransferFulfillmentCreatedPayload(
                fulfillmentCode = "TF-1",
                memberOrderCodes = listOf("TO-1"),
                toWarehouseCode = "WH-B",
            ),
        )

        // 同一 Created 事件重投 3 次：挂接幂等
        repeat(3) { consumer.onFulfillmentCreated(created) }
        var order = orderRepo.findByCode("TO-1")!!
        assertThat(order.fulfillmentCode).isEqualTo("TF-1")
        assertThat(order.status).isEqualTo(TransferStatus.CONFIRMED)

        // Dispatched 重投 2 次：enterWarehouseProcessing 已达态直接返回
        repeat(2) { consumer.onFulfillmentDispatched(dispatchedEvent("TF-1")) }
        order = orderRepo.findByCode("TO-1")!!
        assertThat(order.status).isEqualTo(TransferStatus.WAREHOUSE_PROCESSING)

        // Packed 重投 2 次：WAIT_TRANSPORT 幂等
        repeat(2) { consumer.onFulfillmentPacked(packedEvent("TF-1")) }
        order = orderRepo.findByCode("TO-1")!!
        assertThat(order.status).isEqualTo(TransferStatus.WAIT_TRANSPORT)
    }

    @Test
    @DisplayName("乱序：Packed 先于 Dispatched 到达时被状态守卫跳过，不破坏后续正常推进")
    fun shouldSkipOutOfOrderPackedEventAndStillProgress() {
        submittedPlan()
        confirmedOrder()
        consumer.onFulfillmentCreated(
            TransferFulfillmentCreated(
                aggregateId = "TF-1",
                payload = TransferFulfillmentCreatedPayload(
                    fulfillmentCode = "TF-1",
                    memberOrderCodes = listOf("TO-1"),
                    toWarehouseCode = "WH-B",
                ),
            ),
        )

        // 装箱事件抢跑：CONFIRMED 状态不可 markPacked → 命令幂等跳过（不上抛）
        assertThatCode { consumer.onFulfillmentPacked(packedEvent("TF-1")) }.doesNotThrowAnyException()
        assertThat(orderRepo.findByCode("TO-1")!!.status)
            .isEqualTo(TransferStatus.CONFIRMED)

        // 正常顺序补齐后依旧推进
        consumer.onFulfillmentDispatched(dispatchedEvent("TF-1"))
        consumer.onFulfillmentPacked(packedEvent("TF-1"))
        assertThat(orderRepo.findByCode("TO-1")!!.status)
            .isEqualTo(TransferStatus.WAIT_TRANSPORT)
    }

    @Test
    @DisplayName("重复消费 Transported：流水 (kind, sourceRef) 判重，源仓部分确认只扣一次")
    fun shouldDeduplicateTransportedEventByFlowKey() {
        submittedPlan()
        confirmedOrder()
        consumer.onFulfillmentCreated(
            TransferFulfillmentCreated(
                aggregateId = "TF-1",
                payload = TransferFulfillmentCreatedPayload(
                    fulfillmentCode = "TF-1",
                    memberOrderCodes = listOf("TO-1"),
                    toWarehouseCode = "WH-B",
                ),
            ),
        )
        consumer.onFulfillmentDispatched(dispatchedEvent("TF-1"))
        consumer.onFulfillmentPacked(packedEvent("TF-1"))
        stubConfirmPartial()

        val event = transportedEvent("SHP-1")
        consumer.onFulfillmentTransported(event)
        consumer.onFulfillmentTransported(event)
        consumer.onFulfillmentTransported(event)

        val order = orderRepo.findByCode("TO-1")!!
        assertThat(order.status).isEqualTo(TransferStatus.IN_TRANSIT)
        // 重投不重复触发源仓出库扣减
        verify(inventoryFeignClient, times(1))
            .confirmPartialOutboundOrder(any(String::class.java) ?: "stub", any(ConfirmPartialRequest::class.java) ?: dummyConfirmPartial())
        // DISPATCHED 流水只落一条（按 shipmentCode 判重）
        assertThat(order.totalDispatched()).isEqualTo(10)
    }

    @Test
    @DisplayName("乱序：Delivered 先于 Transported 到达时静默跳过，不产生扣减与完成事件")
    fun shouldSkipEarlyDeliveredEvent() {
        submittedPlan()
        confirmedOrder()
        consumer.onFulfillmentCreated(
            TransferFulfillmentCreated(
                aggregateId = "TF-1",
                payload = TransferFulfillmentCreatedPayload(
                    fulfillmentCode = "TF-1",
                    memberOrderCodes = listOf("TO-1"),
                    toWarehouseCode = "WH-B",
                ),
            ),
        )
        consumer.onFulfillmentDispatched(dispatchedEvent("TF-1"))
        consumer.onFulfillmentPacked(packedEvent("TF-1"))
        stubConfirmPartial()

        // WAIT_TRANSPORT 不允许签收回写 → return false 静默跳过
        assertThatCode { consumer.onFulfillmentDelivered(deliveredEvent("SHP-EARLY")) }.doesNotThrowAnyException()
        verify(inventoryFeignClient, never()).confirmPartialOutboundOrder(any(String::class.java) ?: "stub", any(ConfirmPartialRequest::class.java) ?: dummyConfirmPartial())
        assertThat(publisher.events.filterIsInstance<TransferCompleted>()).isEmpty()

        // 正常顺序到达后完成
        consumer.onFulfillmentTransported(transportedEvent("SHP-1"))
        consumer.onFulfillmentDelivered(deliveredEvent("SHP-1"))

        val order = orderRepo.findByCode("TO-1")!!
        assertThat(order.status).isEqualTo(TransferStatus.COMPLETED)
        assertThat(publisher.events.filterIsInstance<TransferCompleted>()).hasSize(1)
    }

    @Test
    @DisplayName("终态保护：COMPLETED 后重复 Delivered/Transported 不再变更状态、不再发完成事件")
    fun shouldProtectCompletedTerminalStateFromRedelivery() {
        submittedPlan()
        confirmedOrder()
        consumer.onFulfillmentCreated(
            TransferFulfillmentCreated(
                aggregateId = "TF-1",
                payload = TransferFulfillmentCreatedPayload(
                    fulfillmentCode = "TF-1",
                    memberOrderCodes = listOf("TO-1"),
                    toWarehouseCode = "WH-B",
                ),
            ),
        )
        consumer.onFulfillmentDispatched(dispatchedEvent("TF-1"))
        consumer.onFulfillmentPacked(packedEvent("TF-1"))
        stubConfirmPartial()
        consumer.onFulfillmentTransported(transportedEvent("SHP-1"))
        consumer.onFulfillmentDelivered(deliveredEvent("SHP-1"))

        // 终态后两类事件继续重投
        consumer.onFulfillmentDelivered(deliveredEvent("SHP-1"))
        consumer.onFulfillmentTransported(transportedEvent("SHP-1"))

        val order = orderRepo.findByCode("TO-1")!!
        assertThat(order.status).isEqualTo(TransferStatus.COMPLETED)
        assertThat(order.totalDispatched()).isEqualTo(10)
        assertThat(publisher.events.filterIsInstance<TransferCompleted>()).hasSize(1)
        verify(inventoryFeignClient, times(1))
            .confirmPartialOutboundOrder(any(String::class.java) ?: "stub", any(ConfirmPartialRequest::class.java) ?: dummyConfirmPartial())
    }

    @Test
    @DisplayName("OrderConfirmed 乱序/重投：计划缺失或 DRAFT 时跳过，正常推进一次后重复消费幂等")
    fun shouldHandleOrderConfirmedOutOfWorkflowAndRedelivery() {
        submittedPlan()
        confirmedOrder()

        // 未知计划：跳过不抛
        assertThatCode {
            consumer.onOrderConfirmed(
                TransferOrderConfirmed(
                    aggregateId = "TO-X",
                    payload = TransferOrderConfirmedPayload(
                        transferOrderCode = "TO-X",
                        transferPlanCode = "TP-GHOST",
                        toWarehouseCode = "WH-B",
                    ),
                ),
            )
        }.doesNotThrowAnyException()
        assertThat(planRepo.findByCode("TP-1")!!.status)
            .isEqualTo(TransferPlanStatus.SUBMITTED)

        // DRAFT 计划：尚未审批，跳过推进
        val draftPlan = TransferPlan.create("TP-DRAFT", null)
        draftPlan.importQuotaBatch("IMP-DRAFT", listOf(QuotaLineInput("WH-B", "SKU-1", 5)), Operator())
        planRepo.save(draftPlan)
        consumer.onOrderConfirmed(
            TransferOrderConfirmed(
                aggregateId = "TO-1",
                payload = TransferOrderConfirmedPayload(
                    transferOrderCode = "TO-1",
                    transferPlanCode = "TP-DRAFT",
                    toWarehouseCode = "WH-B",
                ),
            ),
        )
        assertThat(planRepo.findByCode("TP-DRAFT")!!.status)
            .isEqualTo(TransferPlanStatus.DRAFT)

        // 已提交计划：推进 PERFORMING；同一事件重投 3 次幂等
        val event = TransferOrderConfirmed(
            aggregateId = "TO-1",
            payload = TransferOrderConfirmedPayload(
                transferOrderCode = "TO-1",
                transferPlanCode = "TP-1",
                toWarehouseCode = "WH-B",
            ),
        )
        repeat(3) { consumer.onOrderConfirmed(event) }
        assertThat(planRepo.findByCode("TP-1")!!.status)
            .isEqualTo(TransferPlanStatus.PERFORMING)
    }
}
