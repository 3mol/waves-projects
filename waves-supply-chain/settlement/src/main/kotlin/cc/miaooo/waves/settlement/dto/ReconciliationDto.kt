package cc.miaooo.waves.settlement.dto

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.DiscrepancyResolution
import cc.miaooo.waves.common.enum.DiscrepancyType
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

data class CreateReconciliationStatementRequest(
    val statementCode: String? = null,
    @field:NotBlank val settlementOrderCode: String,
    val remark: String? = null,
)

data class ReconciliationDiscrepancyInput(
    val discrepancyCode: String? = null,
    val sourceCode: String? = null,
    @field:NotNull val discrepancyType: DiscrepancyType,
    @field:NotNull val systemAmount: BigDecimal,
    @field:NotNull val counterpartyAmount: BigDecimal,
)

data class CounterpartyFeedbackRequest(
    @field:NotNull val counterpartyAmount: BigDecimal,
    @field:Valid val discrepancies: List<ReconciliationDiscrepancyInput> = emptyList(),
    val remark: String? = null,
)

data class ResolveDiscrepancyRequest(
    @field:NotNull val resolution: DiscrepancyResolution,
    val resolutionNote: String? = null,
)

data class ReconciliationDiscrepancyResponse(
    val id: Long? = null,
    val discrepancyCode: String,
    val sourceCode: String?,
    val discrepancyType: DiscrepancyType,
    val systemAmount: BigDecimal,
    val counterpartyAmount: BigDecimal,
    val diffAmount: BigDecimal,
    val resolution: DiscrepancyResolution?,
    val resolutionNote: String?,
    val generatedItemCode: String?,
    val resolvedBy: String?,
    val resolvedAt: LocalDateTime?,
)

data class ReconciliationStatementResponse(
    val id: Long? = null,
    val statementCode: String,
    val settlementOrderCode: String,
    val direction: SettlementDirection,
    val counterpartyType: CounterpartyType,
    val counterpartyCode: String,
    val counterpartyName: String,
    val currencyCode: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val systemAmount: BigDecimal,
    val counterpartyAmount: BigDecimal?,
    val discrepancyAmount: BigDecimal,
    val status: ReconciliationStatus,
    val sentAt: LocalDateTime?,
    val confirmedAt: LocalDateTime?,
    val confirmedBy: String?,
    val remark: String?,
    val discrepancies: List<ReconciliationDiscrepancyResponse>,
    val createdAt: LocalDateTime?,
    val updatedAt: LocalDateTime?,
)

data class ReconciliationSummaryEntry(
    val field: String,
    val value: String,
)

data class ReconciliationExportItemRow(
    val itemCode: String,
    val sourceType: String,
    val sourceCode: String,
    val skuCode: String,
    val currencyCode: String,
    val amount: String,
    val exchangeRate: String,
    val amountBase: String,
    val taxAmount: String,
    val remark: String,
)

data class ReconciliationExportDiscrepancyRow(
    val discrepancyCode: String,
    val sourceCode: String,
    val discrepancyType: String,
    val systemAmount: String,
    val counterpartyAmount: String,
    val diffAmount: String,
    val resolution: String,
    val generatedItemCode: String,
    val resolutionNote: String,
    val resolvedBy: String,
)

data class ReconciliationExportViewResponse(
    val statementCode: String,
    val summary: List<ReconciliationSummaryEntry>,
    val items: List<ReconciliationExportItemRow>,
    val discrepancies: List<ReconciliationExportDiscrepancyRow>,
)
