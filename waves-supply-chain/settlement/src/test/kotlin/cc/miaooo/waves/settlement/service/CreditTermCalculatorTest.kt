package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.settlement.dto.AgingBucket
import cc.miaooo.waves.settlement.entity.CounterpartyCreditTerm
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CreditTermCalculatorTest {

    @Test
    fun `calculates due dates accurately for PREPAID, NET_DAYS, MONTHLY_CLOSE, and disabled or null terms`() {
        val periodEnd = LocalDate.of(2026, 1, 20)
        assertThat(CreditTermCalculator.calculateDueDate(null, periodEnd)).isEqualTo(periodEnd)

        val disabled = CounterpartyCreditTerm().apply {
            termType = CreditTermType.NET_DAYS
            netDays = 30
            status = 0
        }
        assertThat(CreditTermCalculator.calculateDueDate(disabled, periodEnd)).isEqualTo(periodEnd)

        val prepaid = CounterpartyCreditTerm().apply {
            termType = CreditTermType.PREPAID
            status = 1
        }
        assertThat(CreditTermCalculator.calculateDueDate(prepaid, periodEnd)).isEqualTo(periodEnd)

        val net30 = CounterpartyCreditTerm().apply {
            termType = CreditTermType.NET_DAYS
            netDays = 30
            status = 1
        }
        assertThat(CreditTermCalculator.calculateDueDate(net30, periodEnd)).isEqualTo(LocalDate.of(2026, 2, 19))

        // 月结：2026-01-20 <= cutoffDay(25) -> 2026-02-31 截断为 2026-02-28
        val monthly = CounterpartyCreditTerm().apply {
            termType = CreditTermType.MONTHLY_CLOSE
            cutoffDay = 25
            paymentDay = 31
            status = 1
        }
        assertThat(CreditTermCalculator.calculateDueDate(monthly, periodEnd)).isEqualTo(LocalDate.of(2026, 2, 28))

        // 超过截止日：2026-01-26 > 25 -> 顺延至再下个月 2026-03-31
        assertThat(CreditTermCalculator.calculateDueDate(monthly, LocalDate.of(2026, 1, 26)))
            .isEqualTo(LocalDate.of(2026, 3, 31))

        // 2026-03-10 -> 2026-04-31 截断为 2026-04-30
        assertThat(CreditTermCalculator.calculateDueDate(monthly, LocalDate.of(2026, 3, 10)))
            .isEqualTo(LocalDate.of(2026, 4, 30))
    }

    @Test
    fun `classifies all five aging buckets correctly`() {
        assertThat(CreditTermCalculator.classifyAgingBucket(-5)).isEqualTo(AgingBucket.NOT_DUE)
        assertThat(CreditTermCalculator.classifyAgingBucket(0)).isEqualTo(AgingBucket.NOT_DUE)
        assertThat(CreditTermCalculator.classifyAgingBucket(1)).isEqualTo(AgingBucket.OVERDUE_1_30)
        assertThat(CreditTermCalculator.classifyAgingBucket(30)).isEqualTo(AgingBucket.OVERDUE_1_30)
        assertThat(CreditTermCalculator.classifyAgingBucket(31)).isEqualTo(AgingBucket.OVERDUE_31_60)
        assertThat(CreditTermCalculator.classifyAgingBucket(60)).isEqualTo(AgingBucket.OVERDUE_31_60)
        assertThat(CreditTermCalculator.classifyAgingBucket(61)).isEqualTo(AgingBucket.OVERDUE_61_90)
        assertThat(CreditTermCalculator.classifyAgingBucket(90)).isEqualTo(AgingBucket.OVERDUE_61_90)
        assertThat(CreditTermCalculator.classifyAgingBucket(91)).isEqualTo(AgingBucket.OVERDUE_90_PLUS)
    }
}
