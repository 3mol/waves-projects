package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.settlement.dto.AgingBucket
import cc.miaooo.waves.settlement.entity.CounterpartyCreditTerm
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * 往来账期到期日与 AR/AP 账龄分桶纯函数计算器。
 */
object CreditTermCalculator {

    fun calculateDueDate(term: CounterpartyCreditTerm?, periodEnd: LocalDate): LocalDate {
        if (term == null || term.status != 1) return periodEnd
        return when (term.termType) {
            CreditTermType.PREPAID -> periodEnd
            CreditTermType.NET_DAYS -> periodEnd.plusDays(term.netDays.coerceAtLeast(0).toLong())
            CreditTermType.MONTHLY_CLOSE -> {
                val cutoff = (term.cutoffDay ?: 31).coerceIn(1, 31)
                val payDay = (term.paymentDay ?: 1).coerceIn(1, 31)
                val monthsToAdd = if (periodEnd.dayOfMonth <= cutoff) 1L else 2L
                val targetMonth = YearMonth.from(periodEnd).plusMonths(monthsToAdd)
                val clampedDay = payDay.coerceAtMost(targetMonth.lengthOfMonth())
                targetMonth.atDay(clampedDay)
            }
        }
    }

    fun calculateOverdueDays(dueDate: LocalDate, asOfDate: LocalDate): Long =
        ChronoUnit.DAYS.between(dueDate, asOfDate)

    fun classifyAgingBucket(overdueDays: Long): AgingBucket = when {
        overdueDays <= 0L -> AgingBucket.NOT_DUE
        overdueDays <= 30L -> AgingBucket.OVERDUE_1_30
        overdueDays <= 60L -> AgingBucket.OVERDUE_31_60
        overdueDays <= 90L -> AgingBucket.OVERDUE_61_90
        else -> AgingBucket.OVERDUE_90_PLUS
    }
}
