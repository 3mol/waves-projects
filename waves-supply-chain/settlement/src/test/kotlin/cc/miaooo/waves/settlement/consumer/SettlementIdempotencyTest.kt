package cc.miaooo.waves.settlement.consumer

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.PaymentChannel
import cc.miaooo.waves.common.enum.PaymentDirection
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.dto.CreatePaymentRequest
import cc.miaooo.waves.settlement.dto.CreateSettlementOrderRequest
import cc.miaooo.waves.settlement.repository.InMemoryPaymentRepository
import cc.miaooo.waves.settlement.repository.InMemorySettlementItemRepository
import cc.miaooo.waves.settlement.repository.InMemorySettlementOrderRepository
import cc.miaooo.waves.settlement.service.PaymentService
import cc.miaooo.waves.settlement.service.SettlementItemService
import cc.miaooo.waves.settlement.service.SettlementOrderService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * #74 结算幂等与状态机单测：
 * - 重复消费应收/应付/运费结算事件按 (sourceType, sourceCode) 去重，金额不翻倍
 * - 部分收付款推进 PARTIALLY_PAID → PAID → CLOSED，终态与超付/方向错配被拒绝
 * - 负数冲减明细拉低结算总额；已有收付款的结算单不可作废
 *
 * 真实组装：PaymentService 持有真 SettlementOrderService；orderService 内部仅
 * toResponse 的 payments 映射走 @Mock（生产由 Spring @Lazy 解循环，单测以此承接）。
 */
@Tag("settlement")
@ExtendWith(MockitoExtension::class)
class SettlementIdempotencyTest {

    @Mock private lateinit var mappingOnlyPaymentService: PaymentService

    private lateinit var itemRepo: InMemorySettlementItemRepository
    private lateinit var orderRepo: InMemorySettlementOrderRepository
    private lateinit var paymentRepo: InMemoryPaymentRepository
    private lateinit var itemService: SettlementItemService
    private lateinit var orderService: SettlementOrderService
    private lateinit var paymentService: PaymentService
    private lateinit var consumer: SettlementEventConsumer

    @BeforeEach
    fun setUp() {
        itemRepo = InMemorySettlementItemRepository()
        orderRepo = InMemorySettlementOrderRepository()
        paymentRepo = InMemoryPaymentRepository()
        itemService = SettlementItemService(itemRepo)
        orderService = SettlementOrderService(orderRepo, itemService, mappingOnlyPaymentService)
        paymentService = PaymentService(paymentRepo, orderService)
        consumer = SettlementEventConsumer(itemService)
    }

    private fun payload(
        itemCode: String,
        direction: SettlementDirection,
        sourceType: SettlementSourceType,
        sourceCode: String,
        amount: String,
        counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER,
        counterpartyCode: String = "SUP-1",
    ) = SettlementItemPayload(
        itemCode = itemCode,
        direction = direction,
        counterpartyType = counterpartyType,
        counterpartyCode = counterpartyCode,
        sourceType = sourceType,
        sourceCode = sourceCode,
        amount = BigDecimal(amount),
    )

    @Test
    @DisplayName("重复消费四类结算事件：按 (sourceType, sourceCode) 去重，明细与金额不翻倍")
    fun shouldDeduplicateRedeliveredSettlementEvents() {
        val inbound = PurchaseInboundSettlementRequested(
            "IB-1",
            payload("SI-IB-1", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_INBOUND, "IB-1", "100"),
        )
        val ret = PurchaseReturnSettlementRequested(
            "PR-1",
            payload("SI-PR-1", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_RETURN, "PR-1", "-30"),
        )
        val freight = ShipmentFreightSettlementRequested(
            "SHP-1",
            payload(
                "SI-FR-1", SettlementDirection.PAYABLE, SettlementSourceType.SHIPMENT_FREIGHT, "SHP-1", "8",
                counterpartyType = CounterpartyType.LOGISTICS, counterpartyCode = "CR-1",
            ),
        )
        val receivable = SalesOrderReceivableRequested(
            "SO-1",
            payload(
                "SI-SO-1", SettlementDirection.RECEIVABLE, SettlementSourceType.SALES_ORDER, "SO-1", "666",
                counterpartyType = CounterpartyType.CUSTOMER, counterpartyCode = "CUS-1",
            ),
        )

        // 每类事件重投 3 次（模拟 Kafka at-least-once）
        repeat(3) {
            consumer.onPurchaseInbound(inbound)
            consumer.onPurchaseReturn(ret)
            consumer.onShipmentFreight(freight)
            consumer.onSalesOrderReceivable(receivable)
        }

        val items = itemService.rawAll()
        assertThat(items).hasSize(4)
        assertThat(items.map { it.itemCode }).containsExactlyInAnyOrder("SI-IB-1", "SI-PR-1", "SI-FR-1", "SI-SO-1")
        assertThat(items.sumOf { it.amount }).isEqualByComparingTo("744")
        assertThat(itemService.findBySource(SettlementSourceType.PURCHASE_INBOUND, "IB-1")!!.amount)
            .isEqualByComparingTo("100")
    }

    @Test
    @DisplayName("部分收付款状态机：40 → PARTIALLY_PAID、补齐 → PAID、close → CLOSED、终态再付款被拒")
    fun shouldAdvancePaymentStateMachineWithPartialPayments() {
        consumer.onPurchaseInbound(
            PurchaseInboundSettlementRequested(
                "IB-1",
                payload("SI-IB-1", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_INBOUND, "IB-1", "100"),
            ),
        )
        val order = orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SET-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                counterpartyName = "供应商一",
                periodStart = LocalDate.of(2026, 11, 1),
                periodEnd = LocalDate.of(2026, 11, 30),
            ),
        )
        assertThat(order.totalAmount).isEqualByComparingTo("100")

        orderService.confirm("SET-1")
        orderService.reconcile("SET-1")

        paymentService.create(payment("PAY-1", "SET-1", "40"))
        var current = orderRepo.findByCode("SET-1")!!
        assertThat(current.paidAmount).isEqualByComparingTo("40")
        assertThat(current.status).isEqualTo(SettlementOrderStatus.PARTIALLY_PAID)

        paymentService.create(payment("PAY-2", "SET-1", "60"))
        current = orderRepo.findByCode("SET-1")!!
        assertThat(current.paidAmount).isEqualByComparingTo("100")
        assertThat(current.status).isEqualTo(SettlementOrderStatus.PAID)

        orderService.close("SET-1")
        assertThat(orderRepo.findByCode("SET-1")!!.status).isEqualTo(SettlementOrderStatus.CLOSED)

        // 终态保护：CLOSED 后不可再登记收付款
        val e = assertThrows<BusinessException> { paymentService.create(payment("PAY-3", "SET-1", "1")) }
        assertEquals(BusinessException.SETTLEMENT_STATUS_INVALID, e.code)
        assertThat(paymentService.listBySettlement("SET-1")).hasSize(2)
    }

    @Test
    @DisplayName("超付与方向错配：单笔超剩余被拒 3006，收付方向与结算单不符被拒 3009")
    fun shouldRejectOverPaymentAndDirectionMismatch() {
        consumer.onPurchaseInbound(
            PurchaseInboundSettlementRequested(
                "IB-1",
                payload("SI-IB-1", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_INBOUND, "IB-1", "100"),
            ),
        )
        orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SET-2",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                periodStart = LocalDate.of(2026, 11, 1),
                periodEnd = LocalDate.of(2026, 11, 30),
            ),
        )
        orderService.confirm("SET-2")

        val over = assertThrows<BusinessException> { paymentService.create(payment("PAY-1", "SET-2", "101")) }
        assertEquals(BusinessException.PAYMENT_EXCEEDS_TOTAL, over.code)
        assertThat(orderRepo.findByCode("SET-2")!!.paidAmount).isEqualByComparingTo("0")

        paymentService.create(payment("PAY-2", "SET-2", "60"))
        val overRemaining = assertThrows<BusinessException> { paymentService.create(payment("PAY-3", "SET-2", "41")) }
        assertEquals(BusinessException.PAYMENT_EXCEEDS_TOTAL, overRemaining.code)
        assertThat(paymentService.listBySettlement("SET-2")).hasSize(1)

        // 应付单只接受 PAYMENT 方向
        val mismatch = assertThrows<BusinessException> {
            paymentService.create(
                CreatePaymentRequest(
                    paymentCode = "PAY-4",
                    settlementOrderCode = "SET-2",
                    direction = PaymentDirection.RECEIPT,
                    amount = BigDecimal("1"),
                    paidAt = LocalDateTime.now(),
                    channel = PaymentChannel.BANK_TRANSFER,
                ),
            )
        }
        assertEquals(BusinessException.PAYMENT_DIRECTION_MISMATCH, mismatch.code)
    }

    @Test
    @DisplayName("冲减：负数退货明细拉低应付总额，付款净额后整单 PAID")
    fun shouldOffsetPayableTotalWithNegativeReturnItem() {
        consumer.onPurchaseInbound(
            PurchaseInboundSettlementRequested(
                "IB-2",
                payload("SI-IB-2", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_INBOUND, "IB-2", "100"),
            ),
        )
        // 采购退货负数冲抵：同供应商应付 -30
        consumer.onPurchaseReturn(
            PurchaseReturnSettlementRequested(
                "PR-2",
                payload("SI-PR-2", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_RETURN, "PR-2", "-30"),
            ),
        )

        val order = orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SET-3",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                periodStart = LocalDate.of(2026, 11, 1),
                periodEnd = LocalDate.of(2026, 11, 30),
            ),
        )

        assertThat(order.items).hasSize(2)
        assertThat(order.totalAmount).isEqualByComparingTo("70")

        orderService.confirm("SET-3")
        paymentService.create(payment("PAY-5", "SET-3", "70"))
        assertThat(orderRepo.findByCode("SET-3")!!.status).isEqualTo(SettlementOrderStatus.PAID)
    }

    @Test
    @DisplayName("作废保护：已有收付款的结算单不可作废，闲置 DRAFT 单作废后释放明细")
    fun shouldProtectSettlementWithPaymentsFromCancellation() {
        consumer.onPurchaseInbound(
            PurchaseInboundSettlementRequested(
                "IB-3",
                payload("SI-IB-3", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_INBOUND, "IB-3", "50"),
            ),
        )
        orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SET-4",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                periodStart = LocalDate.of(2026, 11, 1),
                periodEnd = LocalDate.of(2026, 11, 30),
            ),
        )
        orderService.confirm("SET-4")
        paymentService.create(payment("PAY-6", "SET-4", "50"))

        val e = assertThrows<BusinessException> { orderService.cancel("SET-4") }
        assertEquals(BusinessException.SETTLEMENT_STATUS_INVALID, e.code)
        assertThat(orderRepo.findByCode("SET-4")!!.status).isEqualTo(SettlementOrderStatus.PAID)

        // 对照：无收付款的 DRAFT 单可作废，明细被释放回未开单池
        consumer.onPurchaseInbound(
            PurchaseInboundSettlementRequested(
                "IB-4",
                payload("SI-IB-4", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_INBOUND, "IB-4", "20"),
            ),
        )
        orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SET-5",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                // 错开周期避免与 SET-4 触发同对象同周期重复校验
                periodStart = LocalDate.of(2026, 12, 1),
                periodEnd = LocalDate.of(2026, 12, 31),
            ),
        )
        orderService.cancel("SET-5")
        assertThat(orderRepo.findByCode("SET-5")!!.status).isEqualTo(SettlementOrderStatus.CANCELLED)
        assertThat(itemService.findBySource(SettlementSourceType.PURCHASE_INBOUND, "IB-4")!!.settlementOrderCode)
            .isNull()
    }

    private fun payment(code: String, orderCode: String, amount: String) = CreatePaymentRequest(
        paymentCode = code,
        settlementOrderCode = orderCode,
        direction = PaymentDirection.PAYMENT,
        amount = BigDecimal(amount),
        paidAt = LocalDateTime.now(),
        channel = PaymentChannel.BANK_TRANSFER,
    )

    @Test
    @DisplayName("并发重复消费同一结算事件：只落一条明细，两次消费幂等返回（#81）")
    fun shouldKeepSingleItemUnderConcurrentDuplicateConsumption() {
        val event = PurchaseInboundSettlementRequested(
            "IB-C1",
            payload("SI-IB-C1", SettlementDirection.PAYABLE, SettlementSourceType.PURCHASE_INBOUND, "IB-C1", "100"),
        )

        // 双线程同时消费同一事件：修复前 findBySource 双双落空 → 两条明细；
        // 修复后 saveIfAbsentBySource 原子判重，只落一条且后到者拿到已存在实体
        val outcomes = runConcurrently(
            listOf(
                { consumer.onPurchaseInbound(event) },
                { consumer.onPurchaseInbound(event) },
            ),
        )

        assertThat(outcomes.count { it == null }).isEqualTo(2)
        val items = itemService.rawAll()
        assertThat(items).hasSize(1)
        assertThat(items.single().itemCode).isEqualTo("SI-IB-C1")
        assertThat(items.single().amount).isEqualByComparingTo("100")
    }
}

/** 并发单测辅助（与 waves-inventory/purchase 测试同款三栅栏模式）：让 N 个任务真正同时进入临界段。 */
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
