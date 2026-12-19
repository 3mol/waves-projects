package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferFulfillmentCancelled
import cc.miaooo.waves.common.event.TransferFulfillmentDelivered
import cc.miaooo.waves.common.event.TransferFulfillmentDeliveredPayload
import cc.miaooo.waves.common.event.TransferFulfillmentOrderSnapshot
import cc.miaooo.waves.common.event.TransferFulfillmentTransported
import cc.miaooo.waves.common.event.TransferFulfillmentTransportedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.event.TransferOrderCancelled
import cc.miaooo.waves.common.event.TransferOrderCancelledPayload
import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.common.event.TransferOrderConfirmedPayload
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.OrderSnapshot
import cc.miaooo.waves.transfer.entity.QuotaLineInput
import cc.miaooo.waves.transfer.entity.TransferFulfillment
import cc.miaooo.waves.transfer.entity.TransferOrder
import cc.miaooo.waves.transfer.entity.TransferPlan
import cc.miaooo.waves.transfer.repository.InMemoryTransferFulfillmentRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferOrderRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferPlanRepository
import cc.miaooo.waves.transfer.repository.TransferFulfillmentRepository
import cc.miaooo.waves.transfer.repository.TransferOrderRepository
import cc.miaooo.waves.transfer.repository.TransferPlanRepository
import cc.miaooo.waves.transfer.service.AggregateLockRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.annotation.EnableTransactionManagement
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * Spring AOP `@Transactional` 代理与事务边界单测：
 * 验证 [TransferDomainEventConsumer] 通过 [TransferEventCommandExecutor] 代理在真实活跃事务内读写仓储，
 * 领域事件仅在事务 commit 之后发布（D2），且 Feign 失败时回滚事务并上抛给 Kafka 重试。
 */
@SpringJUnitConfig(classes = [TransferDomainEventConsumerTxTest.Config::class])
class TransferDomainEventConsumerTxTest {

    @Configuration
    @EnableTransactionManagement
    open class Config {
        @Bean
        open fun transactionManager(): RecordingTransactionManager = RecordingTransactionManager()

        @Bean
        open fun transferPlanRepository(): TxCheckingPlanRepository = TxCheckingPlanRepository()

        @Bean
        open fun transferOrderRepository(): TxCheckingOrderRepository = TxCheckingOrderRepository()

        @Bean
        open fun transferFulfillmentRepository(): TxCheckingFulfillmentRepository = TxCheckingFulfillmentRepository()

        @Bean
        open fun inventoryFeignClient(): InventoryFeignClient = mock(InventoryFeignClient::class.java)

        @Bean
        open fun recordingEventPublisher(txManager: RecordingTransactionManager): RecordingEventPublisher =
            RecordingEventPublisher(txManager)

        @Bean
        open fun aggregateLockRegistry(): AggregateLockRegistry = AggregateLockRegistry()

        @Bean
        open fun transferEventCommandExecutor(
            planRepo: TransferPlanRepository,
            orderRepo: TransferOrderRepository,
            fulfillmentRepo: TransferFulfillmentRepository,
            inventoryFeignClient: InventoryFeignClient,
            eventPublisher: EventPublisher,
        ): TransferEventCommandExecutor = TransferEventCommandExecutor(
            planRepo, orderRepo, fulfillmentRepo, inventoryFeignClient, eventPublisher,
        )

        @Bean
        open fun transferDomainEventConsumer(
            orderRepo: TransferOrderRepository,
            locks: AggregateLockRegistry,
            commandExecutor: TransferEventCommandExecutor,
        ): TransferDomainEventConsumer = TransferDomainEventConsumer(orderRepo, locks, commandExecutor)
    }

    class RecordingTransactionManager : AbstractPlatformTransactionManager() {
        var beginCount = 0
        var commitCount = 0
        var rollbackCount = 0

        override fun doGetTransaction(): Any = Any()

        override fun doBegin(transaction: Any, definition: TransactionDefinition) {
            beginCount++
        }

        override fun doCommit(status: DefaultTransactionStatus) {
            commitCount++
        }

        override fun doRollback(status: DefaultTransactionStatus) {
            rollbackCount++
        }

        fun reset() {
            beginCount = 0
            commitCount = 0
            rollbackCount = 0
        }
    }

    class TxCheckingPlanRepository(
        private val delegate: InMemoryTransferPlanRepository = InMemoryTransferPlanRepository(),
    ) : TransferPlanRepository by delegate {
        var activeTxSaves = 0

        override fun save(entity: TransferPlan): TransferPlan {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "Plan save 必须处于活跃事务内")
            activeTxSaves++
            return delegate.save(entity)
        }

        fun seedDirectly(entity: TransferPlan): TransferPlan = delegate.save(entity)

        fun clearAll() {
            delegate.findAll().mapNotNull { it.id }.forEach { delegate.deleteById(it) }
            activeTxSaves = 0
        }
    }

    class TxCheckingOrderRepository(
        private val delegate: InMemoryTransferOrderRepository = InMemoryTransferOrderRepository(),
    ) : TransferOrderRepository by delegate {
        var activeTxSaves = 0

        override fun save(entity: TransferOrder): TransferOrder {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "Order save 必须处于活跃事务内")
            activeTxSaves++
            return delegate.save(entity)
        }

        fun seedDirectly(entity: TransferOrder): TransferOrder = delegate.save(entity)

        fun clearAll() {
            delegate.findAll().mapNotNull { it.id }.forEach { delegate.deleteById(it) }
            activeTxSaves = 0
        }
    }

    class TxCheckingFulfillmentRepository(
        private val delegate: InMemoryTransferFulfillmentRepository = InMemoryTransferFulfillmentRepository(),
    ) : TransferFulfillmentRepository by delegate {
        var activeTxSaves = 0

        override fun save(entity: TransferFulfillment): TransferFulfillment {
            assertTrue(
                TransactionSynchronizationManager.isActualTransactionActive(),
                "Fulfillment save 必须处于活跃事务内",
            )
            activeTxSaves++
            return delegate.save(entity)
        }

        fun seedDirectly(entity: TransferFulfillment): TransferFulfillment = delegate.save(entity)

        fun clearAll() {
            delegate.findAll().mapNotNull { it.id }.forEach { delegate.deleteById(it) }
            activeTxSaves = 0
        }
    }

    class RecordingEventPublisher(
        private val txManager: RecordingTransactionManager,
    ) : EventPublisher {
        data class RecordedPublish(val event: DomainEvent<*, *>, val commitCountAtPublish: Int)

        val published = mutableListOf<RecordedPublish>()

        override fun publish(event: DomainEvent<*, *>) {
            published += RecordedPublish(event, txManager.commitCount)
        }

        fun clear() = published.clear()
    }

    @Autowired private lateinit var txManager: RecordingTransactionManager
    @Autowired private lateinit var planRepo: TxCheckingPlanRepository
    @Autowired private lateinit var orderRepo: TxCheckingOrderRepository
    @Autowired private lateinit var fulfillmentRepo: TxCheckingFulfillmentRepository
    @Autowired private lateinit var inventoryFeignClient: InventoryFeignClient
    @Autowired private lateinit var publisher: RecordingEventPublisher
    @Autowired private lateinit var consumer: TransferDomainEventConsumer

    @BeforeEach
    fun setUp() {
        planRepo.clearAll()
        orderRepo.clearAll()
        fulfillmentRepo.clearAll()
        publisher.clear()
        txManager.reset()
        reset(inventoryFeignClient)
    }

    private fun seedWaitTransportOrder(code: String, sku: String = "SKU-1", qty: Int = 5): TransferOrder {
        val order = TransferOrder.create(
            transferOrderCode = code,
            transferPlanCode = "TP-1",
            fromWarehouseCode = "WH-A",
            toWarehouseCode = "WH-B",
            items = listOf(SkuQty(sku, qty)),
            remark = null,
        )
        order.confirm(Operator())
        order.recordOutbound("OB-TO-$code")
        order.joinFulfillment("TF-1")
        order.enterWarehouseProcessing()
        order.markPacked()
        order.pullDomainEvents()
        return orderRepo.seedDirectly(order)
    }

    private fun seedInTransitOrder(code: String, sku: String = "SKU-1", qty: Int = 5): TransferOrder {
        val order = seedWaitTransportOrder(code, sku, qty)
        order.applyDispatched("MPS-1", listOf(SkuQty(sku, qty)), allDispatched = true)
        return orderRepo.seedDirectly(order)
    }

    @Test
    fun `onFulfillmentTransported runs separate active transaction per order and confirms partial outbound`() {
        seedWaitTransportOrder("TO-1", "SKU-1", 6)
        seedWaitTransportOrder("TO-2", "SKU-2", 4)
        `when`(
            inventoryFeignClient.confirmPartialOutboundOrder(
                anyString(),
                any(ConfirmPartialRequest::class.java) ?: ConfirmPartialRequest(emptyList()),
            )
        ).thenReturn(ResponseDto.success(OutboundOrderClientResponse()))

        consumer.onFulfillmentTransported(
            TransferFulfillmentTransported(
                aggregateId = "TF-1",
                payload = TransferFulfillmentTransportedPayload(
                    fulfillmentCode = "TF-1",
                    shipmentCode = "MPS-1",
                    orders = listOf(
                        TransferFulfillmentOrderSnapshot("TO-1", listOf(TransferItemSnapshot("SKU-1", 6)), allDispatched = true),
                        TransferFulfillmentOrderSnapshot("TO-2", listOf(TransferItemSnapshot("SKU-2", 4)), allDispatched = true),
                    ),
                ),
            )
        )

        assertEquals(2, txManager.beginCount)
        assertEquals(2, txManager.commitCount)
        assertEquals(0, txManager.rollbackCount)
        assertEquals(2, orderRepo.activeTxSaves)
        assertEquals(TransferStatus.IN_TRANSIT, orderRepo.findByCode("TO-1")!!.status)
        assertEquals(TransferStatus.IN_TRANSIT, orderRepo.findByCode("TO-2")!!.status)
        verify(inventoryFeignClient, times(1))
            .confirmPartialOutboundOrder(
                "OB-TO-TO-1",
                ConfirmPartialRequest(listOf(SkuQty("SKU-1", 6)), shipmentCode = "MPS-1", destinationWarehouseCode = "WH-B"),
            )
        verify(inventoryFeignClient, times(1))
            .confirmPartialOutboundOrder(
                "OB-TO-TO-2",
                ConfirmPartialRequest(listOf(SkuQty("SKU-2", 4)), shipmentCode = "MPS-1", destinationWarehouseCode = "WH-B"),
            )
    }

    @Test
    fun `onFulfillmentDelivered publishes TransferCompleted strictly after commit`() {
        seedInTransitOrder("TO-1", "SKU-1", 5)

        consumer.onFulfillmentDelivered(
            TransferFulfillmentDelivered(
                aggregateId = "TF-1",
                payload = TransferFulfillmentDeliveredPayload(
                    fulfillmentCode = "TF-1",
                    shipmentCode = "MPS-1",
                    orders = listOf(
                        TransferFulfillmentOrderSnapshot("TO-1", listOf(TransferItemSnapshot("SKU-1", 5)), allDelivered = true),
                    ),
                ),
            )
        )

        assertEquals(1, txManager.beginCount)
        assertEquals(1, txManager.commitCount)
        assertEquals(1, orderRepo.activeTxSaves)
        assertEquals(TransferStatus.COMPLETED, orderRepo.findByCode("TO-1")!!.status)
        assertEquals(1, publisher.published.size)
        assertTrue(publisher.published.single().event is TransferCompleted)
        assertEquals(1, publisher.published.single().commitCountAtPublish)
    }

    @Test
    fun `onOrderConfirmed runs startPlanPerforming inside active transaction`() {
        val plan = TransferPlan.create("TP-1", null).apply {
            importQuotaBatch("IMP-1", listOf(QuotaLineInput("WH-B", "SKU-1", 10)), Operator())
            submit(Operator())
        }
        planRepo.seedDirectly(plan)

        consumer.onOrderConfirmed(
            TransferOrderConfirmed(
                aggregateId = "TO-1",
                payload = TransferOrderConfirmedPayload(
                    transferOrderCode = "TO-1",
                    transferPlanCode = "TP-1",
                    toWarehouseCode = "WH-B",
                    operatorId = "system",
                    operatorName = "系统",
                ),
            )
        )

        assertEquals(1, txManager.beginCount)
        assertEquals(1, txManager.commitCount)
        assertEquals(1, planRepo.activeTxSaves)
        assertEquals(TransferPlanStatus.PERFORMING, planRepo.findByCode("TP-1")!!.status)
    }

    @Test
    fun `onOrderCancelled runs fulfillment cancellation in active transaction and publishes after commit`() {
        val order = seedWaitTransportOrder("TO-1", "SKU-1", 5)
        order.cancel("cancel", Operator())
        order.pullDomainEvents()
        orderRepo.seedDirectly(order)

        val fulfillment = TransferFulfillment.createFrom(
            listOf(OrderSnapshot("TO-1", "WH-B", listOf(OrderSnapshot.ItemSnapshot("SKU-1", 5, 0)))),
            "TF-1",
            null,
            Operator(),
        )
        fulfillment.pullDomainEvents()
        fulfillmentRepo.seedDirectly(fulfillment)

        consumer.onOrderCancelled(
            TransferOrderCancelled(
                aggregateId = "TO-1",
                payload = TransferOrderCancelledPayload(
                    transferOrderCode = "TO-1",
                    fulfillmentCode = "TF-1",
                    reason = "cancel",
                    operatorId = "system",
                    operatorName = "系统",
                ),
            )
        )

        assertEquals(1, txManager.beginCount)
        assertEquals(1, txManager.commitCount)
        assertEquals(1, fulfillmentRepo.activeTxSaves)
        assertEquals(TransferFulfillmentStatus.CANCELLED, fulfillmentRepo.findByCode("TF-1")!!.status)
        assertEquals(1, publisher.published.size)
        assertTrue(publisher.published.single().event is TransferFulfillmentCancelled)
        assertEquals(1, publisher.published.single().commitCountAtPublish)
    }

    @Test
    fun `onFulfillmentTransported rolls back transaction when confirmPartialOutboundOrder fails`() {
        seedWaitTransportOrder("TO-1", "SKU-1", 5)
        `when`(
            inventoryFeignClient.confirmPartialOutboundOrder(
                anyString(),
                any(ConfirmPartialRequest::class.java) ?: ConfirmPartialRequest(emptyList()),
            )
        ).thenThrow(RuntimeException("inventory unavailable"))

        assertThrows(RuntimeException::class.java) {
            consumer.onFulfillmentTransported(
                TransferFulfillmentTransported(
                    aggregateId = "TF-1",
                    payload = TransferFulfillmentTransportedPayload(
                        fulfillmentCode = "TF-1",
                        shipmentCode = "MPS-1",
                        orders = listOf(
                            TransferFulfillmentOrderSnapshot("TO-1", listOf(TransferItemSnapshot("SKU-1", 5)), allDispatched = true),
                        ),
                    ),
                )
            )
        }

        assertEquals(1, txManager.beginCount)
        assertEquals(0, txManager.commitCount)
        assertEquals(1, txManager.rollbackCount)
        assertEquals(0, orderRepo.activeTxSaves)
    }

    @Test
    fun `onFulfillmentTransported skips BusinessException idempotently without calling confirmPartialOutboundOrder`() {
        val draftOrder = TransferOrder.create(
            transferOrderCode = "TO-DRAFT",
            transferPlanCode = "TP-1",
            fromWarehouseCode = "WH-A",
            toWarehouseCode = "WH-B",
            items = listOf(SkuQty("SKU-1", 5)),
            remark = null,
        )
        orderRepo.seedDirectly(draftOrder)

        consumer.onFulfillmentTransported(
            TransferFulfillmentTransported(
                aggregateId = "TF-1",
                payload = TransferFulfillmentTransportedPayload(
                    fulfillmentCode = "TF-1",
                    shipmentCode = "MPS-1",
                    orders = listOf(
                        TransferFulfillmentOrderSnapshot("TO-DRAFT", listOf(TransferItemSnapshot("SKU-1", 5)), allDispatched = true),
                    ),
                ),
            )
        )

        assertEquals(1, txManager.beginCount)
        assertEquals(1, txManager.commitCount)
        assertEquals(0, txManager.rollbackCount)
        assertEquals(0, orderRepo.activeTxSaves)
        assertEquals(TransferStatus.DRAFT, orderRepo.findByCode("TO-DRAFT")!!.status)
        verify(inventoryFeignClient, never())
            .confirmPartialOutboundOrder(anyString(), any(ConfirmPartialRequest::class.java) ?: ConfirmPartialRequest(emptyList()))
    }
}
