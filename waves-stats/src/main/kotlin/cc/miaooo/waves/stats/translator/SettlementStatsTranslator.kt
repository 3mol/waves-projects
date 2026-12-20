package cc.miaooo.waves.stats.translator

import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.stats.fact.FreightExpenseFact
import cc.miaooo.waves.stats.fact.ProcurementFact
import cc.miaooo.waves.stats.fact.ProcurementFactType
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.requireNonBlank
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.resolveBaseAmount
import org.springframework.stereotype.Component

/**
 * 结算/采购/运费支出域 ACL 纯函数翻译器。
 *
 * - `PurchaseInboundSettlementRequested` → `ProcurementFact(INBOUND)`
 * - `PurchaseReturnSettlementRequested` → `ProcurementFact(RETURN)`（金额取绝对值便于退货净额展示）
 * - `SettlementAdjustmentRequested` → `ProcurementFact(EXTRA_COST | PRICE_ADJUST)`（保留正负号以支持红冲/折让）
 * - `ShipmentFreightSettlementRequested` → `FreightExpenseFact`
 */
@Component
class SettlementStatsTranslator {

    fun translatePurchaseInbound(event: PurchaseInboundSettlementRequested): ProcurementFact {
        val payload = event.payload
        return ProcurementFact(
            eventId = requireNonBlank(event.eventId, "eventId"),
            sourceTopic = TOPIC_PURCHASE_INBOUND,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            supplierCode = requireNonBlank(payload.counterpartyCode, "counterpartyCode"),
            sourceCode = requireNonBlank(payload.sourceCode, "sourceCode"),
            itemCode = requireNonBlank(payload.itemCode, "itemCode"),
            procurementType = ProcurementFactType.INBOUND,
            amountBase = resolveBaseAmount(payload),
        )
    }

    fun translatePurchaseReturn(event: PurchaseReturnSettlementRequested): ProcurementFact {
        val payload = event.payload
        return ProcurementFact(
            eventId = requireNonBlank(event.eventId, "eventId"),
            sourceTopic = TOPIC_PURCHASE_RETURN,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            supplierCode = requireNonBlank(payload.counterpartyCode, "counterpartyCode"),
            sourceCode = requireNonBlank(payload.sourceCode, "sourceCode"),
            itemCode = requireNonBlank(payload.itemCode, "itemCode"),
            procurementType = ProcurementFactType.RETURN,
            amountBase = resolveBaseAmount(payload).abs(),
        )
    }

    fun translateSettlementAdjustment(event: SettlementAdjustmentRequested): ProcurementFact {
        val payload = event.payload
        val type = when (payload.sourceType) {
            SettlementSourceType.PURCHASE_EXTRA_COST,
            SettlementSourceType.TRANSFER_FREIGHT,
            -> ProcurementFactType.EXTRA_COST
            SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT,
            SettlementSourceType.MANUAL_ADJUSTMENT,
            -> ProcurementFactType.PRICE_ADJUST
            else -> throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "不支持的结算调账来源类型: ${payload.sourceType} (eventId=${event.eventId})",
            )
        }
        return ProcurementFact(
            eventId = requireNonBlank(event.eventId, "eventId"),
            sourceTopic = TOPIC_SETTLEMENT_ADJUSTMENT,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            supplierCode = requireNonBlank(payload.counterpartyCode, "counterpartyCode"),
            sourceCode = requireNonBlank(payload.sourceCode, "sourceCode"),
            itemCode = requireNonBlank(payload.itemCode, "itemCode"),
            procurementType = type,
            amountBase = resolveBaseAmount(payload),
        )
    }

    fun translateShipmentFreight(event: ShipmentFreightSettlementRequested): FreightExpenseFact {
        val payload = event.payload
        return FreightExpenseFact(
            eventId = requireNonBlank(event.eventId, "eventId"),
            sourceTopic = TOPIC_SHIPMENT_FREIGHT,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            carrierCode = requireNonBlank(payload.counterpartyCode, "counterpartyCode"),
            sourceCode = requireNonBlank(payload.sourceCode, "sourceCode"),
            itemCode = requireNonBlank(payload.itemCode, "itemCode"),
            amountBase = resolveBaseAmount(payload),
            currencyCode = requireNonBlank(payload.currencyCode, "currencyCode"),
        )
    }

    companion object {
        const val TOPIC_PURCHASE_INBOUND = "PurchaseInboundSettlementRequested"
        const val TOPIC_PURCHASE_RETURN = "PurchaseReturnSettlementRequested"
        const val TOPIC_SETTLEMENT_ADJUSTMENT = "SettlementAdjustmentRequested"
        const val TOPIC_SHIPMENT_FREIGHT = "ShipmentFreightSettlementRequested"
    }
}
