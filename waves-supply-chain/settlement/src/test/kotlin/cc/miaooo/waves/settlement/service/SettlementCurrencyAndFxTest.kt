package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.common.enum.PaymentChannel
import cc.miaooo.waves.common.enum.PaymentDirection
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.consumer.SettlementEventConsumer
import cc.miaooo.waves.settlement.dto.AgingBucket
import cc.miaooo.waves.settlement.dto.CreatePaymentRequest
import cc.miaooo.waves.settlement.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.dto.CreateSettlementOrderRequest
import cc.miaooo.waves.settlement.dto.UpsertCreditTermRequest
import cc.miaooo.waves.settlement.repository.InMemoryCounterpartyCreditTermRepository
import cc.miaooo.waves.settlement.repository.InMemoryPaymentRepository
import cc.miaooo.waves.settlement.repository.InMemorySettlementItemRepository
import cc.miaooo.waves.settlement.repository.InMemorySettlementOrderRepository
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

class SettlementCurrencyAndFxTest {

    private lateinit var itemService: SettlementItemService
    private lateinit var orderService: SettlementOrderService
    private lateinit var paymentService: PaymentService
    private lateinit var termService: CounterpartyCreditTermService
    private lateinit var consumer: SettlementEventConsumer
    private lateinit var meterRegistry: SimpleMeterRegistry

    @BeforeEach
    fun setUp() {
        val itemRepo = InMemorySettlementItemRepository()
        val orderRepo = InMemorySettlementOrderRepository()
        val paymentRepo = InMemoryPaymentRepository()
        val termRepo = InMemoryCounterpartyCreditTermRepository()
        meterRegistry = SimpleMeterRegistry()

        itemService = SettlementItemService(itemRepo)
        termService = CounterpartyCreditTermService(termRepo)
        lateinit var orderSvcRef: SettlementOrderService
        paymentService = PaymentService(paymentRepo, object : SettlementOrderService(orderRepo, itemService, PaymentService(paymentRepo, mockOrderFallback()), termRepo) {})
        orderSvcRef = SettlementOrderService(orderRepo, itemService, paymentService, termRepo)
        paymentService = PaymentService(paymentRepo, orderSvcRef, NoOpSettlementBaseFinanceClient, meterRegistry)
        orderService = SettlementOrderService(orderRepo, itemService, paymentService, termRepo)
        consumer = SettlementEventConsumer(itemService)
    }

    private fun mockOrderFallback(): SettlementOrderService {
        val dummyOrderRepo = InMemorySettlementOrderRepository()
        val dummyItemSvc = SettlementItemService(InMemorySettlementItemRepository())
        return org.mockito.Mockito.mock(SettlementOrderService::class.java)
    }

    @Test
    fun `enforces single currency per order, allows USD and CNY orders for same period, computes FX gain and loss, and handles aging`() {
        termService.create(
            UpsertCreditTermRequest(
                termCode = "CT-SUP-1",
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                termType = CreditTermType.NET_DAYS,
                netDays = 30,
                defaultCurrency = "USD",
            ),
        )

        val usdItem = itemService.create(
            CreateSettlementItemRequest(
                itemCode = "SI-USD-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                sourceType = SettlementSourceType.PURCHASE_INBOUND,
                sourceCode = "RO-USD-1",
                amount = BigDecimal("100.00"),
                currencyCode = "USD",
                exchangeRate = BigDecimal("7.200000"),
            ),
        )
        assertThat(usdItem.amountBase).isEqualByComparingTo("720.0000")

        val cnyItem = itemService.create(
            CreateSettlementItemRequest(
                itemCode = "SI-CNY-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                sourceType = SettlementSourceType.PURCHASE_INBOUND,
                sourceCode = "RO-CNY-1",
                amount = BigDecimal("500.00"),
                currencyCode = "CNY",
                exchangeRate = BigDecimal("1.000000"),
            ),
        )
        assertThat(cnyItem.amountBase).isEqualByComparingTo("500.0000")

        // 跨币种强制合并抛 3011
        val mismatchEx = assertThrows(BusinessException::class.java) {
            orderService.create(
                CreateSettlementOrderRequest(
                    settlementOrderCode = "SO-BAD",
                    direction = SettlementDirection.PAYABLE,
                    counterpartyType = CounterpartyType.SUPPLIER,
                    counterpartyCode = "SUP-1",
                    periodStart = LocalDate.of(2026, 11, 1),
                    periodEnd = LocalDate.of(2026, 11, 30),
                    currencyCode = "USD",
                    itemCodes = listOf("SI-USD-1", "SI-CNY-1"),
                ),
            )
        }
        assertThat(mismatchEx.code).isEqualTo(BusinessException.SETTLEMENT_CURRENCY_MISMATCH)

        // 同周期可分别开立 USD 与 CNY 结算单
        val usdOrder = orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SO-USD-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                periodStart = LocalDate.of(2026, 11, 1),
                periodEnd = LocalDate.of(2026, 11, 30),
                currencyCode = "USD",
            ),
        )
        assertThat(usdOrder.totalAmount).isEqualByComparingTo("100.0000")
        assertThat(usdOrder.totalAmountBase).isEqualByComparingTo("720.0000")
        assertThat(usdOrder.exchangeRate).isEqualByComparingTo("7.200000")
        assertThat(usdOrder.dueDate).isEqualTo(LocalDate.of(2026, 12, 30))
        assertThat(usdOrder.creditTermCode).isEqualTo("CT-SUP-1")

        val cnyOrder = orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SO-CNY-1",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = "SUP-1",
                periodStart = LocalDate.of(2026, 11, 1),
                periodEnd = LocalDate.of(2026, 11, 30),
                currencyCode = "CNY",
            ),
        )
        assertThat(cnyOrder.totalAmount).isEqualByComparingTo("500.0000")
        assertThat(cnyOrder.currencyCode).isEqualTo("CNY")

        // 应付实付汇兑损益：记账 100 USD = 720，实付汇率 7.10 花 710 -> 收益 +10
        orderService.confirm("SO-USD-1")
        orderService.reconcile("SO-USD-1")
        val payResp = paymentService.create(
            CreatePaymentRequest(
                paymentCode = "PAY-FX-1",
                settlementOrderCode = "SO-USD-1",
                direction = PaymentDirection.PAYMENT,
                amount = BigDecimal("100.00"),
                paidAt = LocalDateTime.of(2026, 12, 15, 10, 0),
                channel = PaymentChannel.BANK_TRANSFER,
                exchangeRate = BigDecimal("7.100000"),
            ),
        )
        assertThat(payResp.amountBase).isEqualByComparingTo("710.0000")
        assertThat(payResp.fxGainLossBase).isEqualByComparingTo("10.0000")
        val refreshedOrder = orderService.getByCode("SO-USD-1")
        assertThat(refreshedOrder.fxGainLossBase).isEqualByComparingTo("10.0000")
        assertThat(refreshedOrder.paidAmountBase).isEqualByComparingTo("710.0000")
        assertThat(
            meterRegistry.get("waves_settlement_fx_gain_loss_base_total")
                .tags("direction", "PAYABLE", "sign", "GAIN").counter().count(),
        ).isEqualTo(10.0)

        // 账龄分析（SO-USD-1 已 PAID 不计入，SO-CNY-1 到期 2026-12-30，截至 2027-01-15 逾期 16 天 -> OVERDUE_1_30）
        val aging = orderService.getAgingAnalysis(LocalDate.of(2027, 1, 15), SettlementDirection.PAYABLE, CounterpartyType.SUPPLIER)
        assertThat(aging.totalCount).isEqualTo(1)
        assertThat(aging.totalUnpaidAmountBase).isEqualByComparingTo("500.0000")
        assertThat(aging.rows[0].bucket).isEqualTo(AgingBucket.OVERDUE_1_30)
        assertThat(aging.rows[0].overdueDays).isEqualTo(16L)
        assertThat(orderService.listAgingRows(LocalDate.of(2027, 1, 15), null, null, 0, 10).total).isEqualTo(1L)
    }

    @Test
    fun `consumes SettlementAdjustmentRequested idempotently with currency metadata and computes RECEIVABLE FX gain`() {
        val adjEvent = SettlementAdjustmentRequested(
            aggregateId = "PPA-ADJ-1",
            payload = SettlementItemPayload(
                itemCode = "SI-PPA-1",
                direction = SettlementDirection.RECEIVABLE,
                counterpartyType = CounterpartyType.CUSTOMER,
                counterpartyCode = "CUST-1",
                sourceType = SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT,
                sourceCode = "PPA-ADJ-1",
                amount = BigDecimal("100.00"),
                currencyCode = "USD",
                exchangeRate = BigDecimal("7.200000"),
                amountBase = BigDecimal("720.0000"),
                taxAmount = BigDecimal("10.00"),
            ),
        )
        consumer.onSettlementAdjustment(adjEvent)
        consumer.onSettlementAdjustment(adjEvent) // 幂等
        val items = itemService.list()
        assertThat(items).hasSize(1)
        assertThat(items[0].currencyCode).isEqualTo("USD")
        assertThat(items[0].amountBase).isEqualByComparingTo("720.0000")
        assertThat(items[0].taxAmount).isEqualByComparingTo("10.0000")

        val arOrder = orderService.create(
            CreateSettlementOrderRequest(
                settlementOrderCode = "SO-AR-1",
                direction = SettlementDirection.RECEIVABLE,
                counterpartyType = CounterpartyType.CUSTOMER,
                counterpartyCode = "CUST-1",
                periodStart = LocalDate.of(2026, 12, 1),
                periodEnd = LocalDate.of(2026, 12, 31),
                currencyCode = "USD",
            ),
        )
        orderService.confirm(arOrder.settlementOrderCode)
        orderService.reconcile(arOrder.settlementOrderCode)

        // 应收：记账 720，实收汇率 7.30 收 730 -> 汇兑收益 +10
        val receipt = paymentService.create(
            CreatePaymentRequest(
                paymentCode = "RCP-FX-1",
                settlementOrderCode = "SO-AR-1",
                direction = PaymentDirection.RECEIPT,
                amount = BigDecimal("100.00"),
                paidAt = LocalDateTime.of(2026, 12, 20, 10, 0),
                channel = PaymentChannel.BANK_TRANSFER,
                exchangeRate = BigDecimal("7.300000"),
            ),
        )
        assertThat(receipt.fxGainLossBase).isEqualByComparingTo("10.0000")
    }
}
