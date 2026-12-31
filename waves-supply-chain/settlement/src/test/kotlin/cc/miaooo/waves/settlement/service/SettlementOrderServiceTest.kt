package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.settlement.entity.SettlementOrder
import cc.miaooo.waves.settlement.repository.InMemorySettlementOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import java.time.LocalDate

@ExtendWith(MockitoExtension::class)
class SettlementOrderServiceTest {

    @Mock private lateinit var settlementItemService: SettlementItemService
    @Mock private lateinit var paymentService: PaymentService

    private lateinit var repository: InMemorySettlementOrderRepository
    private lateinit var service: SettlementOrderService

    @BeforeEach
    fun setUp() {
        repository = InMemorySettlementOrderRepository()
        service = SettlementOrderService(repository, settlementItemService, paymentService)
    }

    private fun saveOrder(
        code: String,
        status: SettlementOrderStatus,
        direction: SettlementDirection,
    ): SettlementOrder {
        return repository.save(
            SettlementOrder().apply {
                settlementOrderCode = code
                this.status = status
                this.direction = direction
                counterpartyType = CounterpartyType.SUPPLIER
                counterpartyCode = "SUP-1"
                counterpartyName = "供应商1"
                periodStart = LocalDate.of(2026, 11, 1)
                periodEnd = LocalDate.of(2026, 11, 22)
            }
        )
    }

    @Test
    fun `stats counts settlement orders by status and list supports multi-status and direction filtering`() {
        saveOrder("SET-1", SettlementOrderStatus.DRAFT, SettlementDirection.PAYABLE)
        saveOrder("SET-2", SettlementOrderStatus.RECONCILED, SettlementDirection.PAYABLE)
        saveOrder("SET-3", SettlementOrderStatus.PARTIALLY_PAID, SettlementDirection.RECEIVABLE)
        saveOrder("SET-4", SettlementOrderStatus.CLOSED, SettlementDirection.RECEIVABLE)

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(4)
        assertThat(stats.byStatus[SettlementOrderStatus.DRAFT.name]).isEqualTo(1)
        assertThat(stats.byStatus[SettlementOrderStatus.RECONCILED.name]).isEqualTo(1)
        assertThat(stats.byStatus[SettlementOrderStatus.PARTIALLY_PAID.name]).isEqualTo(1)
        assertThat(stats.byStatus[SettlementOrderStatus.CLOSED.name]).isEqualTo(1)
        assertThat(stats.byStatus[SettlementOrderStatus.CONFIRMED.name]).isEqualTo(0)

        val multi = service.list(
            page = 0,
            size = 10,
            statuses = listOf(SettlementOrderStatus.RECONCILED, SettlementOrderStatus.PARTIALLY_PAID),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.settlementOrderCode })
            .containsExactlyInAnyOrder("SET-2", "SET-3")

        val receivableOnly = service.list(
            page = 0,
            size = 10,
            statuses = listOf(SettlementOrderStatus.RECONCILED, SettlementOrderStatus.PARTIALLY_PAID),
            direction = SettlementDirection.RECEIVABLE,
        )
        assertThat(receivableOnly.total).isEqualTo(1)
        assertThat(receivableOnly.content.map { it.settlementOrderCode })
            .containsExactly("SET-3")

        val emptyStatuses = service.list(page = 0, size = 10, statuses = emptyList())
        assertThat(emptyStatuses.total).isEqualTo(4)
    }
}
