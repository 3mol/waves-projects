package cc.miaooo.waves.settlement.consumer

import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.settlement.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.service.SettlementItemService
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class SettlementEventConsumer(
    private val settlementItemService: SettlementItemService,
) {

    @KafkaListener(topics = ["PurchaseInboundSettlementRequested"], groupId = GROUP_ID)
    fun onPurchaseInbound(event: PurchaseInboundSettlementRequested) {
        handle(event.payload)
    }

    @KafkaListener(topics = ["PurchaseReturnSettlementRequested"], groupId = GROUP_ID)
    fun onPurchaseReturn(event: PurchaseReturnSettlementRequested) {
        handle(event.payload)
    }

    @KafkaListener(topics = ["ShipmentFreightSettlementRequested"], groupId = GROUP_ID)
    fun onShipmentFreight(event: ShipmentFreightSettlementRequested) {
        handle(event.payload)
    }

    @KafkaListener(topics = ["SalesOrderReceivableRequested"], groupId = GROUP_ID)
    fun onSalesOrderReceivable(event: SalesOrderReceivableRequested) {
        handle(event.payload)
    }

    @KafkaListener(topics = ["SettlementAdjustmentRequested"], groupId = GROUP_ID)
    fun onSettlementAdjustment(event: SettlementAdjustmentRequested) {
        handle(event.payload)
    }

    private fun handle(payload: SettlementItemPayload) {
        settlementItemService.create(payload.toRequest())
    }

    private fun SettlementItemPayload.toRequest() = CreateSettlementItemRequest(
        itemCode = itemCode,
        direction = direction,
        counterpartyType = counterpartyType,
        counterpartyCode = counterpartyCode,
        sourceType = sourceType,
        sourceCode = sourceCode,
        amount = amount,
        quantity = quantity,
        unitPrice = unitPrice,
        remark = remark,
        currencyCode = currencyCode,
        exchangeRate = exchangeRate,
        amountBase = amountBase,
        taxAmount = taxAmount,
    )

    private companion object {
        const val GROUP_ID = "waves-settlement"
    }
}
