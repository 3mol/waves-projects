package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.enum.PaymentDirection
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.settlement.dto.CreatePaymentRequest
import cc.miaooo.waves.settlement.dto.PaymentResponse
import cc.miaooo.waves.settlement.entity.Payment
import cc.miaooo.waves.settlement.repository.PaymentRepository
import org.springframework.context.annotation.Lazy
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

@Service
@Transactional
class PaymentService(
    private val paymentRepository: PaymentRepository,
    @Lazy private val settlementOrderService: SettlementOrderService
) {

    fun create(request: CreatePaymentRequest): PaymentResponse {
        val order = settlementOrderService.findByCode(request.settlementOrderCode)
            ?: throw BusinessException(
                BusinessException.SETTLEMENT_NOT_FOUND,
                "结算单不存在: ${request.settlementOrderCode}"
            )

        if (order.status in setOf(SettlementOrderStatus.CLOSED, SettlementOrderStatus.CANCELLED)) {
            throw BusinessException(
                BusinessException.SETTLEMENT_STATUS_INVALID,
                "结算单已 ${order.status}，不可登记收付款"
            )
        }

        // direction compatibility
        val expectedDir = when (order.direction) {
            SettlementDirection.PAYABLE -> PaymentDirection.PAYMENT
            SettlementDirection.RECEIVABLE -> PaymentDirection.RECEIPT
        }
        if (request.direction != expectedDir) {
            throw BusinessException(
                BusinessException.PAYMENT_DIRECTION_MISMATCH,
                "收付款方向与结算单不匹配: 结算单=${order.direction}, 要求=$expectedDir, 实际=${request.direction}"
            )
        }

        // amount cap
        val remaining = order.totalAmount - order.paidAmount
        if (request.amount.compareTo(remaining) > 0) {
            throw BusinessException(
                BusinessException.PAYMENT_EXCEEDS_TOTAL,
                "收付款超出剩余金额: 剩余=$remaining, 本次=${request.amount}"
            )
        }

        val payment = Payment().apply {
            paymentCode = request.paymentCode
            settlementOrderCode = request.settlementOrderCode
            direction = request.direction
            amount = request.amount
            paidAt = request.paidAt
            channel = request.channel
            voucherNo = request.voucherNo
            remark = request.remark
        }
        paymentRepository.save(payment)
        order.payments.add(payment)

        settlementOrderService.refreshPaymentState(order)
        return toResponse(payment)
    }

    fun getByCode(code: String): PaymentResponse {
        val p = paymentRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.SETTLEMENT_ITEM_NOT_FOUND, "收付款记录不存在: $code")
        return toResponse(p)
    }

    fun listBySettlement(settlementOrderCode: String): List<PaymentResponse> =
        paymentRepository.listBySettlementOrderCode(settlementOrderCode).map { toResponse(it) }

    fun list(page: Int, size: Int): PageResponse<PaymentResponse> {
        val all = paymentRepository.findAll().sortedBy { it.id }
        val from = (page * size).coerceAtMost(all.size)
        val to = (from + size).coerceAtMost(all.size)
        val content = if (from >= to) emptyList() else all.subList(from, to)
        val pageContent = PageImpl(content, PageRequest.of(page, size), all.size.toLong())
        return pageContent.toResponse { toResponse(it) }
    }

    fun toResponse(p: Payment): PaymentResponse = PaymentResponse(
        id = p.id,
        paymentCode = p.paymentCode,
        settlementOrderCode = p.settlementOrderCode,
        direction = p.direction,
        amount = p.amount,
        paidAt = p.paidAt,
        channel = p.channel,
        voucherNo = p.voucherNo,
        remark = p.remark,
        createdAt = p.createdAt
    )

    @Suppress("unused")
    fun totalForSettlement(settlementOrderCode: String): BigDecimal =
        paymentRepository.listBySettlementOrderCode(settlementOrderCode)
            .fold(BigDecimal.ZERO) { acc, p -> acc + p.amount }
}
