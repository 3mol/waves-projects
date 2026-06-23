package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.settlement.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.dto.SettlementItemResponse
import cc.miaooo.waves.settlement.entity.SettlementItem
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class SettlementItemService {

    private val itemMap = ConcurrentHashMap<Long, SettlementItem>()
    private val idGenerator = AtomicLong(1)

    fun create(request: CreateSettlementItemRequest): SettlementItemResponse {
        val existing = itemMap.values.find {
            it.sourceType == request.sourceType && it.sourceCode == request.sourceCode
        }
        if (existing != null) {
            // Idempotent: return existing
            return toResponse(existing)
        }

        val item = SettlementItem().apply {
            id = idGenerator.getAndIncrement()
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
        }
        itemMap[item.id!!] = item
        return toResponse(item)
    }

    fun getByCode(itemCode: String): SettlementItemResponse {
        val item = findByCode(itemCode)
            ?: throw cc.miaooo.waves.common.exception.BusinessException(
                cc.miaooo.waves.common.exception.BusinessException.SETTLEMENT_ITEM_NOT_FOUND,
                "结算明细不存在: $itemCode"
            )
        return toResponse(item)
    }

    fun list(unbilled: Boolean? = null, direction: SettlementDirection? = null): List<SettlementItemResponse> {
        return itemMap.values
            .filter { unbilled != true || it.settlementOrderCode == null }
            .filter { direction == null || it.direction == direction }
            .sortedBy { it.id }
            .map { toResponse(it) }
    }

    fun findBySource(sourceType: cc.miaooo.waves.common.enum.SettlementSourceType, sourceCode: String): SettlementItem? =
        itemMap.values.find { it.sourceType == sourceType && it.sourceCode == sourceCode }

    fun findByCode(itemCode: String): SettlementItem? = itemMap.values.find { it.itemCode == itemCode }

    fun findUnbilled(direction: SettlementDirection, counterpartyType: cc.miaooo.waves.common.enum.CounterpartyType, counterpartyCode: String): List<SettlementItem> =
        itemMap.values.filter {
            it.settlementOrderCode == null &&
                it.direction == direction &&
                it.counterpartyType == counterpartyType &&
                it.counterpartyCode == counterpartyCode
        }

    internal fun rawAll(): List<SettlementItem> = itemMap.values.map { it }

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
        billedAt = it.billedAt
    )
}
