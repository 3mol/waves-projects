package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.settlement.dto.AgingAnalysisResponse
import cc.miaooo.waves.settlement.dto.AgingBucket
import cc.miaooo.waves.settlement.dto.AgingBucketSummary
import cc.miaooo.waves.settlement.dto.AgingRowResponse
import cc.miaooo.waves.settlement.dto.CreateSettlementOrderRequest
import cc.miaooo.waves.settlement.dto.PaymentResponse
import cc.miaooo.waves.settlement.dto.SettlementItemResponse
import cc.miaooo.waves.settlement.dto.SettlementOrderResponse
import cc.miaooo.waves.settlement.entity.SettlementOrder
import cc.miaooo.waves.settlement.repository.CounterpartyCreditTermRepository
import cc.miaooo.waves.settlement.repository.SettlementOrderRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime

@Service
@Transactional
class SettlementOrderService @Autowired constructor(
    private val settlementOrderRepository: SettlementOrderRepository,
    private val settlementItemService: SettlementItemService,
    private val paymentService: PaymentService,
    private val creditTermRepository: CounterpartyCreditTermRepository? = null,
    private val baseFinanceClient: SettlementBaseFinanceClient = NoOpSettlementBaseFinanceClient,
) {

    fun create(request: CreateSettlementOrderRequest): SettlementOrderResponse {
        val normCurrency = SettlementBaseFinanceClient.normalizeCurrency(request.currencyCode)
        if (settlementOrderRepository.findAll().any {
                it.direction == request.direction &&
                    it.counterpartyType == request.counterpartyType &&
                    it.counterpartyCode == request.counterpartyCode &&
                    it.periodStart == request.periodStart &&
                    it.periodEnd == request.periodEnd &&
                    it.currencyCode.equals(normCurrency, ignoreCase = true) &&
                    it.status != SettlementOrderStatus.CANCELLED
            }
        ) {
            throw BusinessException(
                BusinessException.SETTLEMENT_PERIOD_DUPLICATE,
                "同对象同周期同方向同币种结算单已存在: direction=${request.direction}, ${request.counterpartyType}=${request.counterpartyCode}, currency=$normCurrency, period=${request.periodStart}~${request.periodEnd}"
            )
        }

        val toAbsorb = if (!request.itemCodes.isNullOrEmpty()) {
            request.itemCodes.distinct().map { itemCode ->
                val item = settlementItemService.findByCode(itemCode)
                    ?: throw BusinessException(
                        BusinessException.SETTLEMENT_ITEM_NOT_FOUND,
                        "结算明细不存在: $itemCode",
                    )
                if (item.settlementOrderCode != null) {
                    throw BusinessException(
                        BusinessException.SETTLEMENT_ITEM_ALREADY_BILLED,
                        "结算明细已被结算单吸收: itemCode=$itemCode, order=${item.settlementOrderCode}",
                    )
                }
                if (item.direction != request.direction ||
                    item.counterpartyType != request.counterpartyType ||
                    item.counterpartyCode != request.counterpartyCode
                ) {
                    throw BusinessException(
                        BusinessException.SETTLEMENT_DIRECTION_MISMATCH,
                        "结算明细方向或往来方不匹配: itemCode=$itemCode",
                    )
                }
                if (!item.currencyCode.equals(normCurrency, ignoreCase = true)) {
                    throw BusinessException(
                        BusinessException.SETTLEMENT_CURRENCY_MISMATCH,
                        "禁止跨币种合并结算: 结算单币种=$normCurrency, 明细 $itemCode 币种=${item.currencyCode}",
                    )
                }
                item
            }
        } else {
            settlementItemService.findUnbilledByCurrency(
                request.direction,
                request.counterpartyType,
                request.counterpartyCode,
                normCurrency,
            )
        }

        val creditTerm = creditTermRepository
            ?.findByCounterparty(request.counterpartyType, request.counterpartyCode)
            ?.takeIf { it.status == 1 }

        val order = SettlementOrder().apply {
            settlementOrderCode = request.settlementOrderCode
            direction = request.direction
            counterpartyType = request.counterpartyType
            counterpartyCode = request.counterpartyCode
            counterpartyName = request.counterpartyName
            periodStart = request.periodStart
            periodEnd = request.periodEnd
            status = SettlementOrderStatus.DRAFT
            remark = request.remark
            currencyCode = normCurrency
            creditTermCode = creditTerm?.termCode
            dueDate = CreditTermCalculator.calculateDueDate(creditTerm, request.periodEnd)
        }

        toAbsorb.forEach { item ->
            item.settlementOrderCode = order.settlementOrderCode
            order.items.add(item)
        }
        refreshOrderAmounts(order, normCurrency, request.periodEnd)

        settlementOrderRepository.save(order)
        return toResponse(order)
    }

    internal fun refreshOrderAmounts(
        order: SettlementOrder,
        currencyCode: String = order.currencyCode,
        asOfDate: LocalDate = order.periodEnd,
    ) {
        val total = SettlementBaseFinanceClient.roundAmount(
            order.items.fold(BigDecimal.ZERO) { acc, it -> acc + it.amount },
        )
        val totalBase = SettlementBaseFinanceClient.roundAmount(
            order.items.fold(BigDecimal.ZERO) { acc, it -> acc + it.amountBase },
        )
        order.totalAmount = total
        order.totalAmountBase = totalBase
        order.exchangeRate = when {
            currencyCode.equals(baseFinanceClient.baseCurrency, ignoreCase = true) ->
                SettlementBaseFinanceClient.IDENTITY_RATE
            total.signum() != 0 ->
                totalBase.divide(total, SettlementBaseFinanceClient.RATE_SCALE, RoundingMode.HALF_UP).abs()
                    .takeIf { it.signum() > 0 } ?: SettlementBaseFinanceClient.IDENTITY_RATE
            baseFinanceClient.validationEnabled ->
                runCatching { baseFinanceClient.resolveRate(currencyCode, baseFinanceClient.baseCurrency, asOfDate) }
                    .getOrDefault(SettlementBaseFinanceClient.IDENTITY_RATE)
            else -> SettlementBaseFinanceClient.IDENTITY_RATE
        }
    }

    fun getByCode(code: String): SettlementOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SETTLEMENT_NOT_FOUND, "结算单不存在: $code")
        return toResponse(order)
    }

    fun list(
        page: Int = 0,
        size: Int = 20,
        counterpartyCode: String? = null,
        statuses: List<SettlementOrderStatus>? = null,
        direction: SettlementDirection? = null
    ): PageResponse<SettlementOrderResponse> {
        val filtered = settlementOrderRepository.findAll()
            .filter { counterpartyCode == null || it.counterpartyCode == counterpartyCode }
            .filter { statuses.isNullOrEmpty() || it.status in statuses }
            .filter { direction == null || it.direction == direction }
            .sortedByDescending { it.id }

        val from = (page * size).coerceAtMost(filtered.size)
        val to = (from + size).coerceAtMost(filtered.size)
        val content = if (from >= to) emptyList() else filtered.subList(from, to)

        val pageContent = PageRequest.of(page, size)
            .let { org.springframework.data.domain.PageImpl(content, it, filtered.size.toLong()) }
        return pageContent.toResponse { toResponse(it) }
    }

    fun stats(): StatusStatsResponse {
        val byStatus = SettlementOrderStatus.entries.associate {
            it.name to settlementOrderRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun listByCounterparty(type: CounterpartyType, code: String): List<SettlementOrderResponse> =
        settlementOrderRepository.findAll()
            .filter { it.counterpartyType == type && it.counterpartyCode == code }
            .sortedBy { it.id }
            .map { toResponse(it) }

    fun getAgingAnalysis(
        asOfDate: LocalDate = LocalDate.now(),
        direction: SettlementDirection? = null,
        counterpartyType: CounterpartyType? = null,
    ): AgingAnalysisResponse {
        val rows = computeAgingRows(asOfDate, direction, counterpartyType)
        val bucketMap = AgingBucket.entries.associateWith { mutableListOf<AgingRowResponse>() }
        rows.forEach { bucketMap[it.bucket]?.add(it) }
        val summaries = AgingBucket.entries.map { bucket ->
            val list = bucketMap[bucket].orEmpty()
            AgingBucketSummary(
                bucket = bucket,
                count = list.size,
                unpaidAmountBase = SettlementBaseFinanceClient.roundAmount(
                    list.fold(BigDecimal.ZERO) { acc, r -> acc + r.unpaidAmountBase },
                ),
            )
        }
        val totalUnpaidBase = SettlementBaseFinanceClient.roundAmount(
            rows.fold(BigDecimal.ZERO) { acc, r -> acc + r.unpaidAmountBase },
        )
        return AgingAnalysisResponse(
            asOfDate = asOfDate,
            direction = direction,
            counterpartyType = counterpartyType,
            totalCount = rows.size,
            totalUnpaidAmountBase = totalUnpaidBase,
            buckets = summaries,
            rows = rows,
        )
    }

    fun listAgingRows(
        asOfDate: LocalDate = LocalDate.now(),
        direction: SettlementDirection? = null,
        counterpartyType: CounterpartyType? = null,
        page: Int = 0,
        size: Int = 200,
    ): PageResponse<AgingRowResponse> {
        val rows = computeAgingRows(asOfDate, direction, counterpartyType)
        val from = (page * size).coerceAtMost(rows.size)
        val to = (from + size).coerceAtMost(rows.size)
        val content = if (from >= to) emptyList() else rows.subList(from, to)
        val pageObj = PageImpl(content, PageRequest.of(page, size), rows.size.toLong())
        return pageObj.toResponse { it }
    }

    private fun computeAgingRows(
        asOfDate: LocalDate,
        direction: SettlementDirection?,
        counterpartyType: CounterpartyType?,
    ): List<AgingRowResponse> = settlementOrderRepository.findAll()
        .filter {
            it.status !in setOf(
                SettlementOrderStatus.PAID,
                SettlementOrderStatus.CLOSED,
                SettlementOrderStatus.CANCELLED,
            )
        }
        .filter { direction == null || it.direction == direction }
        .filter { counterpartyType == null || it.counterpartyType == counterpartyType }
        .map { order ->
            val due = order.dueDate ?: order.periodEnd
            val overdueDays = CreditTermCalculator.calculateOverdueDays(due, asOfDate)
            val unpaid = SettlementBaseFinanceClient.roundAmount((order.totalAmount - order.paidAmount).max(BigDecimal.ZERO))
            val unpaidBase = SettlementBaseFinanceClient.roundAmount(unpaid.multiply(order.exchangeRate))
            AgingRowResponse(
                settlementOrderCode = order.settlementOrderCode,
                direction = order.direction,
                counterpartyType = order.counterpartyType,
                counterpartyCode = order.counterpartyCode,
                counterpartyName = order.counterpartyName,
                currencyCode = order.currencyCode,
                status = order.status,
                periodStart = order.periodStart,
                periodEnd = order.periodEnd,
                dueDate = due,
                overdueDays = overdueDays,
                bucket = CreditTermCalculator.classifyAgingBucket(overdueDays),
                totalAmount = order.totalAmount,
                paidAmount = order.paidAmount,
                unpaidAmount = unpaid,
                unpaidAmountBase = unpaidBase,
            )
        }
        .sortedWith(compareByDescending<AgingRowResponse> { it.overdueDays }.thenBy { it.settlementOrderCode })

    fun confirm(code: String): SettlementOrderResponse {
        val order = requireByCode(code)
        requireStatus(order, SettlementOrderStatus.DRAFT, "confirm")
        order.status = SettlementOrderStatus.CONFIRMED
        order.confirmedAt = LocalDateTime.now()
        return toResponse(order)
    }

    fun reconcile(code: String): SettlementOrderResponse {
        val order = requireByCode(code)
        requireStatus(order, SettlementOrderStatus.CONFIRMED, "reconcile")
        order.status = SettlementOrderStatus.RECONCILED
        order.reconciledAt = LocalDateTime.now()
        return toResponse(order)
    }

    fun cancel(code: String): SettlementOrderResponse {
        val order = requireByCode(code)
        if (order.status !in setOf(SettlementOrderStatus.DRAFT, SettlementOrderStatus.CONFIRMED)) {
            throw BusinessException(
                BusinessException.SETTLEMENT_STATUS_INVALID,
                "仅 DRAFT/CONFIRMED 可作废，当前状态: ${order.status}"
            )
        }
        if (order.payments.isNotEmpty()) {
            throw BusinessException(
                BusinessException.SETTLEMENT_STATUS_INVALID,
                "已有收付款记录，不可作废"
            )
        }
        // Release items
        order.items.forEach { it.settlementOrderCode = null }
        order.items.clear()
        order.totalAmount = BigDecimal.ZERO
        order.totalAmountBase = BigDecimal.ZERO
        order.status = SettlementOrderStatus.CANCELLED
        return toResponse(order)
    }

    fun close(code: String): SettlementOrderResponse {
        val order = requireByCode(code)
        requireStatus(order, SettlementOrderStatus.PAID, "close")
        order.status = SettlementOrderStatus.CLOSED
        order.closedAt = LocalDateTime.now()
        return toResponse(order)
    }

    /**
     * Called by PaymentService after a payment is recorded to refresh paidAmount + status.
     */
    internal fun refreshPaymentState(order: SettlementOrder): SettlementOrderResponse {
        order.paidAmount = order.payments.fold(BigDecimal.ZERO) { acc, p -> acc + p.amount }
        order.paidAmountBase = SettlementBaseFinanceClient.roundAmount(
            order.payments.fold(BigDecimal.ZERO) { acc, p -> acc + p.amountBase },
        )
        order.fxGainLossBase = SettlementBaseFinanceClient.roundAmount(
            order.payments.fold(BigDecimal.ZERO) { acc, p -> acc + p.fxGainLossBase },
        )
        when {
            order.paidAmount.compareTo(order.totalAmount) >= 0 ->
                order.status = SettlementOrderStatus.PAID
            order.paidAmount.compareTo(BigDecimal.ZERO) > 0 ->
                if (order.status in setOf(SettlementOrderStatus.RECONCILED, SettlementOrderStatus.PARTIALLY_PAID)) {
                    order.status = SettlementOrderStatus.PARTIALLY_PAID
                }
        }
        return toResponse(order)
    }

    internal fun findByCode(code: String): SettlementOrder? =
        settlementOrderRepository.findByCode(code)

    internal fun requireByCode(code: String): SettlementOrder =
        findByCode(code) ?: throw BusinessException(
            BusinessException.SETTLEMENT_NOT_FOUND, "结算单不存在: $code"
        )

    private fun requireStatus(order: SettlementOrder, expected: SettlementOrderStatus, action: String) {
        if (order.status != expected) {
            throw BusinessException(
                BusinessException.SETTLEMENT_STATUS_INVALID,
                "无法执行 $action: 当前状态 ${order.status}, 要求 $expected"
            )
        }
    }

    fun toResponse(o: SettlementOrder): SettlementOrderResponse = SettlementOrderResponse(
        id = o.id,
        settlementOrderCode = o.settlementOrderCode,
        direction = o.direction,
        counterpartyType = o.counterpartyType,
        counterpartyCode = o.counterpartyCode,
        counterpartyName = o.counterpartyName,
        periodStart = o.periodStart,
        periodEnd = o.periodEnd,
        totalAmount = o.totalAmount,
        paidAmount = o.paidAmount,
        status = o.status,
        items = o.items.map { settlementItemService.toResponse(it) },
        payments = o.payments.map { paymentService.toResponse(it) },
        remark = o.remark,
        createdAt = o.createdAt,
        confirmedAt = o.confirmedAt,
        reconciledAt = o.reconciledAt,
        closedAt = o.closedAt,
        currencyCode = o.currencyCode,
        exchangeRate = o.exchangeRate,
        totalAmountBase = o.totalAmountBase,
        paidAmountBase = o.paidAmountBase,
        fxGainLossBase = o.fxGainLossBase,
        dueDate = o.dueDate,
        creditTermCode = o.creditTermCode,
        updatedAt = o.updatedAt,
    )

    // helper exposed for PaymentService
    fun toResponseItem(it: cc.miaooo.waves.settlement.entity.SettlementItem): SettlementItemResponse =
        settlementItemService.toResponse(it)

    fun toResponsePayment(p: cc.miaooo.waves.settlement.entity.Payment): PaymentResponse =
        paymentService.toResponse(p)
}
