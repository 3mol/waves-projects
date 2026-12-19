package cc.miaooo.waves.stats.translator

import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.stats.fact.FulfillmentMilestoneFact
import cc.miaooo.waves.stats.fact.FulfillmentMilestoneType
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.requireNonBlank
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.requireNonNegative
import cc.miaooo.waves.stats.translator.StatsTranslationSupport.scaleAmount
import org.springframework.stereotype.Component
import java.math.BigDecimal

/**
 * 履约里程碑域 ACL 纯函数翻译器。
 *
 * 注：`ShipmentCompleted` 携带的头程运费仅记录在事实日志中，投影时不叠加到 `overview.freightBase`
 * （运费支出统一以 `ShipmentFreightSettlementRequested` 为准，防止双计）。
 */
@Component
class FulfillmentStatsTranslator {

    fun translateShipmentCompleted(event: ShipmentCompleted): FulfillmentMilestoneFact {
        val eventId = requireNonBlank(event.eventId, "eventId")
        val payload = event.payload
        val shipmentCode = requireNonBlank(payload.shipmentCode, "shipmentCode")
        val destinationWarehouseCode = requireNonBlank(payload.destinationWarehouseCode, "destinationWarehouseCode")
        val itemsQty = payload.boxes.sumOf { box ->
            box.items.sumOf { item -> requireNonNegative(item.quantity, "boxes.items.quantity") }
        }
        val headFreightBase = payload.freight
            ?.let { scaleAmount(it.multiply(payload.freightExchangeRate ?: BigDecimal.ONE)) }
            ?: scaleAmount(BigDecimal.ZERO)

        return FulfillmentMilestoneFact(
            eventId = eventId,
            sourceTopic = TOPIC_SHIPMENT_COMPLETED,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            milestoneType = FulfillmentMilestoneType.SHIPMENT_COMPLETED,
            referenceCode = shipmentCode,
            destinationWarehouseCode = destinationWarehouseCode,
            completedCount = 1,
            itemsQty = itemsQty,
            headFreightBase = headFreightBase,
        )
    }

    fun translateTransferCompleted(event: TransferCompleted): FulfillmentMilestoneFact {
        val eventId = requireNonBlank(event.eventId, "eventId")
        val payload = event.payload
        val transferOrderCode = requireNonBlank(payload.transferOrderCode, "transferOrderCode")
        val toWarehouseCode = requireNonBlank(payload.toWarehouseCode, "toWarehouseCode")
        val itemsQty = payload.items.sumOf { item ->
            requireNonNegative(item.quantity, "items.quantity")
        }

        return FulfillmentMilestoneFact(
            eventId = eventId,
            sourceTopic = TOPIC_TRANSFER_COMPLETED,
            aggregateId = requireNonBlank(event.aggregateId, "aggregateId"),
            occurredAt = event.occurredAt,
            statDate = event.occurredAt.toLocalDate(),
            milestoneType = FulfillmentMilestoneType.TRANSFER_COMPLETED,
            referenceCode = transferOrderCode,
            destinationWarehouseCode = toWarehouseCode,
            completedCount = 1,
            itemsQty = itemsQty,
            headFreightBase = scaleAmount(BigDecimal.ZERO),
        )
    }

    companion object {
        const val TOPIC_SHIPMENT_COMPLETED = "ShipmentCompleted"
        const val TOPIC_TRANSFER_COMPLETED = "TransferCompleted"
    }
}
