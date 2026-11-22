package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.settlement.dto.CreateSettlementOrderRequest
import cc.miaooo.waves.settlement.dto.PaymentResponse
import cc.miaooo.waves.settlement.dto.SettlementItemResponse
import cc.miaooo.waves.settlement.dto.SettlementOrderResponse
import cc.miaooo.waves.settlement.entity.SettlementOrder
import cc.miaooo.waves.settlement.repository.SettlementOrderRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime

@Service
@Transactional
class SettlementOrderService(
    private val settlementOrderRepository: SettlementOrderRepository,
    private val settlementItemService: SettlementItemService,
    private val paymentService: PaymentService
) {

    fun create(request: CreateSettlementOrderRequest): SettlementOrderResponse {
        if (settlementOrderRepository.findAll().any {
                it.direction == request.direction &&
                    it.counterpartyType == request.counterpartyType &&
                    it.counterpartyCode == request.counterpartyCode &&
                    it.periodStart == request.periodStart &&
                    it.periodEnd == request.periodEnd &&
                    it.status != SettlementOrderStatus.CANCELLED
            }
        ) {
            throw BusinessException(
                BusinessException.SETTLEMENT_PERIOD_DUPLICATE,
                "同对象同周期同方向结算单已存在: direction=${request.direction}, ${request.counterpartyType}=${request.counterpartyCode}, period=${request.periodStart}~${request.periodEnd}"
            )
        }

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
        }

        // Absorb unbilled items matching direction + counterparty
        val toAbsorb = settlementItemService.findUnbilled(
            request.direction,
            request.counterpartyType,
            request.counterpartyCode
        )
        toAbsorb.forEach { item ->
            item.settlementOrderCode = order.settlementOrderCode
            order.items.add(item)
        }
        order.totalAmount = order.items.fold(BigDecimal.ZERO) { acc, it -> acc + it.amount }

        settlementOrderRepository.save(order)
        return toResponse(order)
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
        closedAt = o.closedAt
    )

    // helper exposed for PaymentService
    fun toResponseItem(it: cc.miaooo.waves.settlement.entity.SettlementItem): SettlementItemResponse =
        settlementItemService.toResponse(it)

    fun toResponsePayment(p: cc.miaooo.waves.settlement.entity.Payment): PaymentResponse =
        paymentService.toResponse(p)
}
