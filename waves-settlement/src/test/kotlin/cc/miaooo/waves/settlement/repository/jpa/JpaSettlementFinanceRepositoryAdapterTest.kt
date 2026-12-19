package cc.miaooo.waves.settlement.repository.jpa

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.settlement.entity.CounterpartyCreditTerm
import cc.miaooo.waves.settlement.entity.ReconciliationStatement
import cc.miaooo.waves.settlement.entity.SettlementItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class JpaSettlementFinanceRepositoryAdapterTest {

    @Mock private lateinit var termInner: JpaCounterpartyCreditTermRepositoryInner
    @Mock private lateinit var stmtInner: JpaReconciliationStatementRepositoryInner
    @Mock private lateinit var itemInner: JpaSettlementItemRepositoryInner

    private val pageable = PageRequest.of(0, 10)

    @Test
    fun `delegates credit term, reconciliation statement, and currency-filtered unbilled item queries`() {
        val term = CounterpartyCreditTerm().apply { id = 1L; termCode = "CT-1" }
        val termAdapter = JpaCounterpartyCreditTermRepositoryAdapter(termInner)
        `when`(termInner.save(term)).thenReturn(term)
        `when`(termInner.findById(1L)).thenReturn(Optional.of(term))
        `when`(termInner.findAll()).thenReturn(listOf(term))
        `when`(termInner.findAll(pageable)).thenReturn(PageImpl(listOf(term), pageable, 1))
        `when`(termInner.existsById(1L)).thenReturn(true)
        `when`(termInner.findByTermCode("CT-1")).thenReturn(term)
        `when`(termInner.findByCounterpartyTypeAndCounterpartyCode(CounterpartyType.SUPPLIER, "SUP-1")).thenReturn(term)
        `when`(termInner.search(CounterpartyType.SUPPLIER, "SUP-1", 1, pageable)).thenReturn(PageImpl(listOf(term), pageable, 1))

        assertThat(termAdapter.save(term)).isSameAs(term)
        assertThat(termAdapter.findById(1L)).isSameAs(term)
        assertThat(termAdapter.findAll()).containsExactly(term)
        assertThat(termAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(termAdapter.deleteById(1L)).isTrue()
        assertThat(termAdapter.findByTermCode("CT-1")).isSameAs(term)
        assertThat(termAdapter.findByCounterparty(CounterpartyType.SUPPLIER, "SUP-1")).isSameAs(term)
        assertThat(termAdapter.search(CounterpartyType.SUPPLIER, " SUP-1 ", 1, pageable).totalElements).isEqualTo(1)

        val stmt = ReconciliationStatement().apply { id = 2L; statementCode = "RCS-1" }
        val stmtAdapter = JpaReconciliationStatementRepositoryAdapter(stmtInner)
        `when`(stmtInner.save(stmt)).thenReturn(stmt)
        `when`(stmtInner.findById(2L)).thenReturn(Optional.of(stmt))
        `when`(stmtInner.findAll()).thenReturn(listOf(stmt))
        `when`(stmtInner.findAll(pageable)).thenReturn(PageImpl(listOf(stmt), pageable, 1))
        `when`(stmtInner.existsById(2L)).thenReturn(false)
        `when`(stmtInner.findByStatementCode("RCS-1")).thenReturn(stmt)
        `when`(stmtInner.findFirstBySettlementOrderCodeAndStatusNot("SO-1", ReconciliationStatus.CANCELLED)).thenReturn(stmt)
        `when`(stmtInner.search("SUP-1", "SO-1", ReconciliationStatus.DRAFT, pageable)).thenReturn(PageImpl(listOf(stmt), pageable, 1))

        assertThat(stmtAdapter.save(stmt)).isSameAs(stmt)
        assertThat(stmtAdapter.findById(2L)).isSameAs(stmt)
        assertThat(stmtAdapter.findAll()).containsExactly(stmt)
        assertThat(stmtAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(stmtAdapter.deleteById(2L)).isFalse()
        assertThat(stmtAdapter.findByCode("RCS-1")).isSameAs(stmt)
        assertThat(stmtAdapter.findActiveBySettlementOrderCode("SO-1")).isSameAs(stmt)
        assertThat(stmtAdapter.search(" SUP-1 ", " SO-1 ", ReconciliationStatus.DRAFT, pageable).totalElements).isEqualTo(1)

        val item = SettlementItem().apply { id = 3L; itemCode = "SI-1"; currencyCode = "USD" }
        val itemAdapter = JpaSettlementItemRepositoryAdapter(itemInner)
        `when`(
            itemInner.findByDirectionAndCounterpartyTypeAndCounterpartyCodeAndCurrencyCodeAndSettlementOrderCodeIsNull(
                SettlementDirection.PAYABLE, CounterpartyType.SUPPLIER, "SUP-1", "USD",
            ),
        ).thenReturn(listOf(item))
        assertThat(
            itemAdapter.findUnbilledByCurrency(SettlementDirection.PAYABLE, CounterpartyType.SUPPLIER, "SUP-1", "usd"),
        ).containsExactly(item)
    }
}
