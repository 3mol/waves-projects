package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.inventory.service.InboundOrderService
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class ShipmentCompletedConsumer(
    private val inboundOrderService: InboundOrderService
) {

    @KafkaListener(topics = ["ShipmentCompleted"], groupId = GROUP_ID)
    fun onShipmentCompleted(event: ShipmentCompleted) {
        val inboundOrderCode = "IB-MPS-${event.payload.shipmentCode}"
        inboundOrderService.confirmTransferShipmentIfProcessing(inboundOrderCode, event.payload)
    }

    private companion object {
        const val GROUP_ID = "waves-inventory"
    }
}
