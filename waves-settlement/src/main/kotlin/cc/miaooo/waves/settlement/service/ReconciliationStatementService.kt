package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.DiscrepancyResolution
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.settlement.dto.CounterpartyFeedbackRequest
import cc.miaooo.waves.settlement.dto.CreateReconciliationStatementRequest
import cc.miaooo.waves.settlement.dto.ReconciliationDiscrepancyResponse
import cc.miaooo.waves.settlement.dto.ReconciliationExportDiscrepancyRow
import cc.miaooo.waves.settlement.dto.ReconciliationExportItemRow
import cc.miaooo.waves.settlement.dto.ReconciliationExportViewResponse
import cc.miaooo.waves.settlement.dto.ReconciliationStatementResponse
import cc.miaooo.waves.settlement.dto.ReconciliationSummaryEntry
import cc.miaooo.waves.settlement.dto.ResolveDiscrepancyRequest
import cc.miaooo.waves.settlement.entity.ReconciliationDiscrepancy
import cc.miaooo.waves.settlement.entity.ReconciliationStatement
import cc.miaooo.waves.settlement.entity.SettlementItem
import cc.miaooo.waves.settlement.repository.ReconciliationStatementRepository
import cc.miaooo.waves.settlement.repository.SettlementItemRepository
import cc.miaooo.waves.settlement.repository.SettlementOrderRepository
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.UUID

/**
 * 对账单与差异核销工作流服务。
 * 状态机：`DRAFT -> SENT -> (DISPUTED -> resolve all) -> CONFIRMED -> 联动结算单 RECONCILED`；支持 `CANCELLED`。
 */
@Service
@Transactional
class ReconciliationStatementService @Autowired constructor(
    private val statementRepository: ReconciliationStatementRepository,
    private val orderRepository: SettlementOrderRepository,
    private val itemRepository: SettlementItemRepository,
    private val settlementOrderService: SettlementOrderService,
    private val meterRegistry: MeterRegistry? = null,
) {

    fun create(request: CreateReconciliationStatementRequest): ReconciliationStatementResponse {
        val order = orderRepository.findByCode(request.settlementOrderCode)
            ?: throw BusinessException(
                BusinessException.SETTLEMENT_NOT_FOUND,
                "结算单不存在: ${request.settlementOrderCode}",
            )
        if (order.status != SettlementOrderStatus.CONFIRMED) {
            throw BusinessException(
                BusinessException.SETTLEMENT_STATUS_INVALID,
                "仅 CONFIRMED 结算单可创建对账单，当前状态: ${order.status}",
            )
        }
        if (statementRepository.findActiveBySettlementOrderCode(order.settlementOrderCode) != null) {
            throw BusinessException(
                BusinessException.RECONCILIATION_CODE_DUPLICATE,
                "结算单已存在有效对账单: ${order.settlementOrderCode}",
            )
        }
        val code = request.statementCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: "RCS-${UUID.randomUUID().toString().replace("-", "").take(12).uppercase()}"
        if (statementRepository.findByCode(code) != null) {
            throw BusinessException(
                BusinessException.RECONCILIATION_CODE_DUPLICATE,
                "对账单编码已存在: $code",
            )
        }

        val statement = ReconciliationStatement().apply {
            statementCode = code
            settlementOrderCode = order.settlementOrderCode
            direction = order.direction
            counterpartyType = order.counterpartyType
            counterpartyCode = order.counterpartyCode
            counterpartyName = order.counterpartyName
            currencyCode = order.currencyCode
            periodStart = order.periodStart
            periodEnd = order.periodEnd
            systemAmount = SettlementBaseFinanceClient.roundAmount(order.totalAmount)
            status = ReconciliationStatus.DRAFT
            remark = request.remark
        }
        return statementRepository.save(statement).toResponse()
    }

    @Transactional(readOnly = true)
    fun getByCode(statementCode: String): ReconciliationStatementResponse =
        requireByCode(statementCode).toResponse()

    @Transactional(readOnly = true)
    fun list(
        counterpartyCode: String? = null,
        settlementOrderCode: String? = null,
        status: ReconciliationStatus? = null,
        page: Int = 0,
        size: Int = 20,
    ): PageResponse<ReconciliationStatementResponse> =
        statementRepository.search(counterpartyCode, settlementOrderCode, status, PageRequest.of(page, size))
            .toResponse { it.toResponse() }

    fun send(statementCode: String): ReconciliationStatementResponse {
        val stmt = requireByCode(statementCode)
        if (stmt.status != ReconciliationStatus.DRAFT) {
            throw BusinessException(
                BusinessException.RECONCILIATION_STATUS_INVALID,
                "仅 DRAFT 状态可发出对账单，当前状态: ${stmt.status}",
            )
        }
        stmt.status = ReconciliationStatus.SENT
        stmt.sentAt = LocalDateTime.now()
        return statementRepository.save(stmt).toResponse()
    }

    fun recordCounterpartyFeedback(
        statementCode: String,
        request: CounterpartyFeedbackRequest,
    ): ReconciliationStatementResponse {
        val stmt = requireByCode(statementCode)
        if (stmt.status !in setOf(ReconciliationStatus.SENT, ReconciliationStatus.DISPUTED)) {
            throw BusinessException(
                BusinessException.RECONCILIATION_STATUS_INVALID,
                "仅 SENT/DISPUTED 状态可回填对方金额，当前状态: ${stmt.status}",
            )
        }
        val cpAmount = SettlementBaseFinanceClient.roundAmount(request.counterpartyAmount)
        val diff = SettlementBaseFinanceClient.roundAmount(cpAmount.subtract(stmt.systemAmount))
        stmt.counterpartyAmount = cpAmount
        stmt.discrepancyAmount = diff
        if (request.remark != null) {
            stmt.remark = request.remark
        }

        request.discrepancies.forEach { d ->
            val discCode = d.discrepancyCode?.trim()?.takeIf { it.isNotEmpty() }
                ?: "RCD-${UUID.randomUUID().toString().replace("-", "").take(12).uppercase()}"
            val discDiff = SettlementBaseFinanceClient.roundAmount(d.counterpartyAmount.subtract(d.systemAmount))
            stmt.discrepancies.add(
                ReconciliationDiscrepancy().apply {
                    this.discrepancyCode = discCode
                    this.sourceCode = d.sourceCode?.trim()?.takeIf { it.isNotEmpty() }
                    this.discrepancyType = d.discrepancyType
                    this.systemAmount = SettlementBaseFinanceClient.roundAmount(d.systemAmount)
                    this.counterpartyAmount = SettlementBaseFinanceClient.roundAmount(d.counterpartyAmount)
                    this.diffAmount = discDiff
                },
            )
        }

        if (diff.signum() == 0 && stmt.discrepancies.none { it.resolution == null }) {
            confirmInternal(stmt)
        } else {
            stmt.status = ReconciliationStatus.DISPUTED
        }
        return statementRepository.save(stmt).toResponse()
    }

    fun resolveDiscrepancy(
        statementCode: String,
        discrepancyCode: String,
        request: ResolveDiscrepancyRequest,
    ): ReconciliationStatementResponse {
        val stmt = requireByCode(statementCode)
        if (stmt.status != ReconciliationStatus.DISPUTED) {
            throw BusinessException(
                BusinessException.RECONCILIATION_STATUS_INVALID,
                "仅 DISPUTED 状态可核销差异，当前状态: ${stmt.status}",
            )
        }
        val disc = stmt.discrepancies.firstOrNull { it.discrepancyCode == discrepancyCode }
            ?: throw BusinessException(
                BusinessException.RECONCILIATION_NOT_FOUND,
                "对账差异明细不存在: $discrepancyCode",
            )
        if (disc.resolution != null) {
            throw BusinessException(
                BusinessException.RECONCILIATION_STATUS_INVALID,
                "差异已核销，请勿重复处理: $discrepancyCode",
            )
        }

        val order = orderRepository.findByCode(stmt.settlementOrderCode)
            ?: throw BusinessException(
                BusinessException.SETTLEMENT_NOT_FOUND,
                "关联结算单不存在: ${stmt.settlementOrderCode}",
            )
        val operator = AuthContextHolder.get()?.let { it.userCode ?: it.username } ?: "SYSTEM"

        when (request.resolution) {
            DiscrepancyResolution.ADJUST_SETTLEMENT -> {
                val adjItemCode = "SI-ADJ-${UUID.randomUUID().toString().replace("-", "").take(12).uppercase()}"
                val adjAmount = SettlementBaseFinanceClient.roundAmount(disc.diffAmount)
                val adjBase = SettlementBaseFinanceClient.roundAmount(adjAmount.multiply(order.exchangeRate))
                val adjItem = SettlementItem().apply {
                    this.itemCode = adjItemCode
                    this.direction = order.direction
                    this.counterpartyType = order.counterpartyType
                    this.counterpartyCode = order.counterpartyCode
                    this.sourceType = SettlementSourceType.MANUAL_ADJUSTMENT
                    this.sourceCode = "${stmt.statementCode}:${disc.discrepancyCode}"
                    this.amount = adjAmount
                    this.amountBase = adjBase
                    this.currencyCode = order.currencyCode
                    this.exchangeRate = order.exchangeRate
                    this.settlementOrderCode = order.settlementOrderCode
                    this.remark = request.resolutionNote ?: "对账差异调账(${disc.discrepancyCode})"
                    this.billedAt = LocalDateTime.now()
                }
                itemRepository.save(adjItem)
                order.items.add(adjItem)
                settlementOrderService.refreshOrderAmounts(order)
                orderRepository.save(order)
                stmt.systemAmount = SettlementBaseFinanceClient.roundAmount(order.totalAmount)
                stmt.discrepancyAmount = stmt.counterpartyAmount?.let {
                    SettlementBaseFinanceClient.roundAmount(it.subtract(stmt.systemAmount))
                } ?: BigDecimal.ZERO
                disc.generatedItemCode = adjItemCode
            }

            DiscrepancyResolution.DEFER_NEXT_PERIOD -> {
                val targetSource = disc.sourceCode
                if (targetSource != null) {
                    val matched = order.items.firstOrNull { it.sourceCode == targetSource }
                    if (matched != null) {
                        matched.settlementOrderCode = null
                        itemRepository.save(matched)
                        order.items.remove(matched)
                        settlementOrderService.refreshOrderAmounts(order)
                        orderRepository.save(order)
                        stmt.systemAmount = SettlementBaseFinanceClient.roundAmount(order.totalAmount)
                        stmt.discrepancyAmount = stmt.counterpartyAmount?.let {
                            SettlementBaseFinanceClient.roundAmount(it.subtract(stmt.systemAmount))
                        } ?: BigDecimal.ZERO
                    }
                }
            }

            DiscrepancyResolution.REJECTED -> {
                // 维持我方原数，关闭差异争议
            }
        }

        disc.resolution = request.resolution
        disc.resolutionNote = request.resolutionNote?.take(500)
        disc.resolvedBy = operator
        disc.resolvedAt = LocalDateTime.now()

        meterRegistry?.counter(
            "waves_settlement_reconciliation_discrepancy_total",
            "type", disc.discrepancyType.name,
            "resolution", request.resolution.name,
        )?.increment()

        return statementRepository.save(stmt).toResponse()
    }

    fun confirm(statementCode: String): ReconciliationStatementResponse {
        val stmt = requireByCode(statementCode)
        if (stmt.status !in setOf(ReconciliationStatus.SENT, ReconciliationStatus.DISPUTED)) {
            throw BusinessException(
                BusinessException.RECONCILIATION_STATUS_INVALID,
                "仅 SENT/DISPUTED 状态可确认对账单，当前状态: ${stmt.status}",
            )
        }
        if (stmt.discrepancies.any { it.resolution == null }) {
            throw BusinessException(
                BusinessException.RECONCILIATION_UNRESOLVED_DISCREPANCY,
                "存在未核销的对账差异，禁止确认: $statementCode",
            )
        }
        confirmInternal(stmt)
        return statementRepository.save(stmt).toResponse()
    }

    fun cancel(statementCode: String): ReconciliationStatementResponse {
        val stmt = requireByCode(statementCode)
        if (stmt.status == ReconciliationStatus.CONFIRMED) {
            throw BusinessException(
                BusinessException.RECONCILIATION_STATUS_INVALID,
                "已确认的对账单不可作废: $statementCode",
            )
        }
        stmt.status = ReconciliationStatus.CANCELLED
        return statementRepository.save(stmt).toResponse()
    }

    @Transactional(readOnly = true)
    fun getExportView(statementCode: String): ReconciliationExportViewResponse {
        val stmt = requireByCode(statementCode)
        val order = orderRepository.findByCode(stmt.settlementOrderCode)
            ?: throw BusinessException(
                BusinessException.SETTLEMENT_NOT_FOUND,
                "关联结算单不存在: ${stmt.settlementOrderCode}",
            )
        val summary = listOf(
            ReconciliationSummaryEntry("对账单号", stmt.statementCode),
            ReconciliationSummaryEntry("结算单号", stmt.settlementOrderCode),
            ReconciliationSummaryEntry("方向", stmt.direction.name),
            ReconciliationSummaryEntry("往来方类型", stmt.counterpartyType.name),
            ReconciliationSummaryEntry("往来方编码", stmt.counterpartyCode),
            ReconciliationSummaryEntry("往来方名称", stmt.counterpartyName),
            ReconciliationSummaryEntry("币种", stmt.currencyCode),
            ReconciliationSummaryEntry("周期开始", stmt.periodStart.toString()),
            ReconciliationSummaryEntry("周期结束", stmt.periodEnd.toString()),
            ReconciliationSummaryEntry("系统金额", stmt.systemAmount.toPlainString()),
            ReconciliationSummaryEntry("对方确认金额", stmt.counterpartyAmount?.toPlainString().orEmpty()),
            ReconciliationSummaryEntry("差异金额", stmt.discrepancyAmount.toPlainString()),
            ReconciliationSummaryEntry("状态", stmt.status.name),
        )
        val items = order.items.map { item ->
            ReconciliationExportItemRow(
                itemCode = item.itemCode,
                sourceType = item.sourceType.name,
                sourceCode = item.sourceCode,
                skuCode = item.skuCode.orEmpty(),
                currencyCode = item.currencyCode,
                amount = item.amount.toPlainString(),
                exchangeRate = item.exchangeRate.toPlainString(),
                amountBase = item.amountBase.toPlainString(),
                taxAmount = item.taxAmount.toPlainString(),
                remark = item.remark.orEmpty(),
            )
        }
        val discrepancies = stmt.discrepancies.map { d ->
            ReconciliationExportDiscrepancyRow(
                discrepancyCode = d.discrepancyCode,
                sourceCode = d.sourceCode.orEmpty(),
                discrepancyType = d.discrepancyType.name,
                systemAmount = d.systemAmount.toPlainString(),
                counterpartyAmount = d.counterpartyAmount.toPlainString(),
                diffAmount = d.diffAmount.toPlainString(),
                resolution = d.resolution?.name.orEmpty(),
                generatedItemCode = d.generatedItemCode.orEmpty(),
                resolutionNote = d.resolutionNote.orEmpty(),
                resolvedBy = d.resolvedBy.orEmpty(),
            )
        }
        return ReconciliationExportViewResponse(
            statementCode = stmt.statementCode,
            summary = summary,
            items = items,
            discrepancies = discrepancies,
        )
    }

    private fun confirmInternal(stmt: ReconciliationStatement) {
        val operator = AuthContextHolder.get()?.let { it.userCode ?: it.username } ?: "SYSTEM"
        stmt.status = ReconciliationStatus.CONFIRMED
        stmt.confirmedAt = LocalDateTime.now()
        stmt.confirmedBy = operator
        val order = orderRepository.findByCode(stmt.settlementOrderCode)
        if (order != null && order.status == SettlementOrderStatus.CONFIRMED) {
            settlementOrderService.reconcile(order.settlementOrderCode)
        }
    }

    private fun requireByCode(statementCode: String): ReconciliationStatement =
        statementRepository.findByCode(statementCode)
            ?: throw BusinessException(
                BusinessException.RECONCILIATION_NOT_FOUND,
                "对账单不存在: $statementCode",
            )

    private fun ReconciliationStatement.toResponse() = ReconciliationStatementResponse(
        id = id,
        statementCode = statementCode,
        settlementOrderCode = settlementOrderCode,
        direction = direction,
        counterpartyType = counterpartyType,
        counterpartyCode = counterpartyCode,
        counterpartyName = counterpartyName,
        currencyCode = currencyCode,
        periodStart = periodStart,
        periodEnd = periodEnd,
        systemAmount = systemAmount,
        counterpartyAmount = counterpartyAmount,
        discrepancyAmount = discrepancyAmount,
        status = status,
        sentAt = sentAt,
        confirmedAt = confirmedAt,
        confirmedBy = confirmedBy,
        remark = remark,
        discrepancies = discrepancies.map {
            ReconciliationDiscrepancyResponse(
                id = it.id,
                discrepancyCode = it.discrepancyCode,
                sourceCode = it.sourceCode,
                discrepancyType = it.discrepancyType,
                systemAmount = it.systemAmount,
                counterpartyAmount = it.counterpartyAmount,
                diffAmount = it.diffAmount,
                resolution = it.resolution,
                resolutionNote = it.resolutionNote,
                generatedItemCode = it.generatedItemCode,
                resolvedBy = it.resolvedBy,
                resolvedAt = it.resolvedAt,
            )
        },
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
