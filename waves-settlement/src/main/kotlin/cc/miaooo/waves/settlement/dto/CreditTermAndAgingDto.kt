package cc.miaooo.waves.settlement.dto

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.CreditTermType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

data class UpsertCreditTermRequest(
    @field:NotBlank val termCode: String,
    @field:NotNull val counterpartyType: CounterpartyType,
    @field:NotBlank val counterpartyCode: String,
    @field:NotNull val termType: CreditTermType,
    val netDays: Int = 0,
    val cutoffDay: Int? = null,
    val paymentDay: Int? = null,
    val defaultCurrency: String = "CNY",
    val creditLimitBase: BigDecimal? = null,
    val status: Int = 1,
)

data class UpdateCreditTermRequest(
    @field:NotNull val termType: CreditTermType,
    val netDays: Int = 0,
    val cutoffDay: Int? = null,
    val paymentDay: Int? = null,
    val defaultCurrency: String = "CNY",
    val creditLimitBase: BigDecimal? = null,
    val status: Int = 1,
)

data class CounterpartyCreditTermResponse(
    val id: Long? = null,
    val termCode: String,
    val counterpartyType: CounterpartyType,
    val counterpartyCode: String,
    val termType: CreditTermType,
    val netDays: Int,
    val cutoffDay: Int?,
    val paymentDay: Int?,
    val defaultCurrency: String,
    val creditLimitBase: BigDecimal?,
    val status: Int,
    val createdAt: LocalDateTime? = null,
    val updatedAt: LocalDateTime? = null,
)

enum class AgingBucket(val label: String) {
    NOT_DUE("未到期"),
    OVERDUE_1_30("逾期 1-30 天"),
    OVERDUE_31_60("逾期 31-60 天"),
    OVERDUE_61_90("逾期 61-90 天"),
    OVERDUE_90_PLUS("逾期 90 天以上"),
}

data class AgingBucketSummary(
    val bucket: AgingBucket,
    val count: Int,
    val unpaidAmountBase: BigDecimal,
)

data class AgingRowResponse(
    val settlementOrderCode: String,
    val direction: SettlementDirection,
    val counterpartyType: CounterpartyType,
    val counterpartyCode: String,
    val counterpartyName: String,
    val currencyCode: String,
    val status: SettlementOrderStatus,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val dueDate: LocalDate,
    val overdueDays: Long,
    val bucket: AgingBucket,
    val totalAmount: BigDecimal,
    val paidAmount: BigDecimal,
    val unpaidAmount: BigDecimal,
    val unpaidAmountBase: BigDecimal,
)

data class AgingAnalysisResponse(
    val asOfDate: LocalDate,
    val direction: SettlementDirection?,
    val counterpartyType: CounterpartyType?,
    val totalCount: Int,
    val totalUnpaidAmountBase: BigDecimal,
    val buckets: List<AgingBucketSummary>,
    val rows: List<AgingRowResponse>,
)
