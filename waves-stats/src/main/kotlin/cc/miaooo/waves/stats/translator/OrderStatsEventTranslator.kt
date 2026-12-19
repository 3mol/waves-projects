package cc.miaooo.waves.stats.translator

import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.stats.fact.RevenueRecognizedFact
import cc.miaooo.waves.stats.fact.SalesOrderFact
import cc.miaooo.waves.stats.fact.SalesOrderItemFact
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.requireNonBlank
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.requireNonNegative
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.resolveBaseAmount
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.resolveTaxAmountBase
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleAmount
import org.springframework.stereotype.Component
import java.math.BigDecimal

/**
 * 订单域 ACL 纯函数翻译器：
 * - `PlatformOrderReceived` → [SalesOrderFact]（仅记录订单/GMV/平台 SKU 销量，不直接记营收）
 * - `SalesOrderReceivableRequested` → [RevenueRecognizedFact]（以应收确认口径记本位币收入）
 */
@Component
class OrderStatsEventTranslator {

    fun translatePlatformOrder(event: PlatformOrderReceived): SalesOrderFact {
        val eventId = requireNonBlank(event.eventId, "eventId")
        val payload = event.payload
        val salesOrderCode = requireNonBlank(payload.salesOrderCode, "salesOrderCode")
        val platformOrderNo = requireNonBlank(payload.platformOrderNo, "platformOrderNo")
        val shopCode = requireNonBlank(payload.shopCode, "shopCode")

        val translatedItems = payload.items.mapIndexed { idx, item ->
            val platformSku = requireNonBlank(item.platformSku, "items[$idx].platformSku")
            val qty = requireNonNegative(item.quantity, "items[$idx].quantity")
            val unitPrice = requireNonNegative(item.unitPrice, "items[$idx].unitPrice")
            SalesOrderItemFact(
                platformSku = platformSku,
                quantity = qty,
                unitPrice = scaleAmount(unitPrice),
                amountBase = scaleAmount(unitPrice.multiply(BigDecimal.valueOf(qty.toLong()))),
            )
        }

        return SalesOrderFact(
            eventId = eventId,
            sourceTopic = TOPIC_PLATFORM_ORDER_RECEIVED,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = payload.placedAt,
            statDate = payload.placedAt.toLocalDate(),
            salesOrderCode = salesOrderCode,
            platformOrderNo = platformOrderNo,
            salesPlatform = payload.salesPlatform.name,
            shopCode = shopCode,
            orderCount = 1,
            items = translatedItems,
        )
    }

    fun translateSalesOrderReceivable(event: SalesOrderReceivableRequested): RevenueRecognizedFact {
        val eventId = requireNonBlank(event.eventId, "eventId")
        val payload = event.payload
        val itemCode = requireNonBlank(payload.itemCode, "itemCode")
        val sourceCode = requireNonBlank(payload.sourceCode, "sourceCode")
        val counterpartyCode = requireNonBlank(payload.counterpartyCode, "counterpartyCode")
        val currencyCode = requireNonBlank(payload.currencyCode, "currencyCode")

        return RevenueRecognizedFact(
            eventId = eventId,
            sourceTopic = TOPIC_SALES_ORDER_RECEIVABLE_REQUESTED,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            sourceCode = sourceCode,
            itemCode = itemCode,
            counterpartyCode = counterpartyCode,
            amountBase = resolveBaseAmount(payload),
            currencyCode = currencyCode,
            taxAmountBase = resolveTaxAmountBase(payload),
        )
    }

    companion object {
        const val TOPIC_PLATFORM_ORDER_RECEIVED = "PlatformOrderReceived"
        const val TOPIC_SALES_ORDER_RECEIVABLE_REQUESTED = "SalesOrderReceivableRequested"
    }
}
