package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.dto.SettlementItemResponse
import cc.miaooo.waves.settlement.entity.SettlementItem
import cc.miaooo.waves.settlement.repository.SettlementItemRepository
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Service
@Transactional
class SettlementItemService(private val settlementItemRepository: SettlementItemRepository) {

    fun create(request: CreateSettlementItemRequest): SettlementItemResponse {
        val existing = settlementItemRepository.findBySource(request.sourceType, request.sourceCode)
        if (existing != null) {
            // Idempotent: return existing（串行重放快路径）
            return toResponse(existing)
        }

        val normCurrency = SettlementBaseFinanceClient.normalizeCurrency(request.currencyCode)
        val normRate = SettlementBaseFinanceClient.roundRate(request.exchangeRate)
        if (normRate.signum() <= 0) {
            throw BusinessException(
                BusinessException.EXCHANGE_RATE_INVALID,
                "结算明细汇率必须大于 0: exchangeRate=${request.exchangeRate}",
            )
        }
        val computedBase = request.amountBase?.let { SettlementBaseFinanceClient.roundAmount(it) }
            ?: SettlementBaseFinanceClient.roundAmount(request.amount.multiply(normRate))

        val item = SettlementItem().apply {
            itemCode = request.itemCode
            direction = request.direction
            counterpartyType = request.counterpartyType
            counterpartyCode = request.counterpartyCode
            sourceType = request.sourceType
            sourceCode = request.sourceCode
            amount = request.amount
            quantity = request.quantity
            unitPrice = request.unitPrice
            remark = request.remark
            billedAt = LocalDateTime.now()
            currencyCode = normCurrency
            exchangeRate = normRate
            amountBase = computedBase
            taxAmount = SettlementBaseFinanceClient.roundAmount(request.taxAmount)
            skuCode = request.skuCode?.trim()?.takeIf { it.isNotEmpty() }
        }
        // 原子按来源落库（#81）：并发窗口内同来源只落一条，后到者拿到已存在实体原样返回
        val persisted = settlementItemRepository.saveIfAbsentBySource(item)
        return toResponse(persisted)
    }

    fun getByCode(itemCode: String): SettlementItemResponse {
        val item = findByCode(itemCode)
            ?: throw cc.miaooo.waves.common.exception.BusinessException(
                cc.miaooo.waves.common.exception.BusinessException.SETTLEMENT_ITEM_NOT_FOUND,
                "结算明细不存在: $itemCode"
            )
        return toResponse(item)
    }

    fun list(
        unbilled: Boolean? = null,
        direction: SettlementDirection? = null
    ): List<SettlementItemResponse> {
        return settlementItemRepository.findAll()
            .filter { unbilled != true || it.settlementOrderCode == null }
            .filter { direction == null || it.direction == direction }
            .sortedBy { it.id }
            .map { toResponse(it) }
    }

    fun list(
        page: Int,
        size: Int,
        unbilled: Boolean? = null,
        direction: SettlementDirection? = null
    ): PageResponse<SettlementItemResponse> {
        val filtered = settlementItemRepository.findAll()
            .filter { unbilled != true || it.settlementOrderCode == null }
            .filter { direction == null || it.direction == direction }
            .sortedBy { it.id }

        val from = (page * size).coerceAtMost(filtered.size)
        val to = (from + size).coerceAtMost(filtered.size)
        val content = if (from >= to) emptyList() else filtered.subList(from, to)

        val pageContent = PageImpl(content, PageRequest.of(page, size), filtered.size.toLong())
        return pageContent.toResponse { toResponse(it) }
    }

    fun findBySource(sourceType: cc.miaooo.waves.common.enum.SettlementSourceType, sourceCode: String): SettlementItem? =
        settlementItemRepository.findBySource(sourceType, sourceCode)

    fun findByCode(itemCode: String): SettlementItem? = settlementItemRepository.findByCode(itemCode)

    fun findUnbilled(direction: SettlementDirection, counterpartyType: cc.miaooo.waves.common.enum.CounterpartyType, counterpartyCode: String): List<SettlementItem> =
        settlementItemRepository.findUnbilled(direction, counterpartyType, counterpartyCode)

    fun findUnbilledByCurrency(
        direction: SettlementDirection,
        counterpartyType: cc.miaooo.waves.common.enum.CounterpartyType,
        counterpartyCode: String,
        currencyCode: String,
    ): List<SettlementItem> =
        settlementItemRepository.findUnbilledByCurrency(
            direction,
            counterpartyType,
            counterpartyCode,
            SettlementBaseFinanceClient.normalizeCurrency(currencyCode),
        )

    internal fun rawAll(): List<SettlementItem> = settlementItemRepository.findAll()

    fun toResponse(it: SettlementItem): SettlementItemResponse = SettlementItemResponse(
        id = it.id,
        itemCode = it.itemCode,
        direction = it.direction,
        counterpartyType = it.counterpartyType,
        counterpartyCode = it.counterpartyCode,
        sourceType = it.sourceType,
        sourceCode = it.sourceCode,
        amount = it.amount,
        quantity = it.quantity,
        unitPrice = it.unitPrice,
        remark = it.remark,
        settlementOrderCode = it.settlementOrderCode,
        billedAt = it.billedAt,
        currencyCode = it.currencyCode,
        exchangeRate = it.exchangeRate,
        amountBase = it.amountBase,
        taxAmount = it.taxAmount,
        skuCode = it.skuCode,
        createdAt = it.createdAt,
        updatedAt = it.updatedAt,
    )
}
