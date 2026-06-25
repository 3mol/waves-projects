package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.transfer.service.BoxService
import cc.miaooo.waves.transfer.service.TransferOrderService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class TransferShipmentConsumer(
    private val boxService: BoxService,
    private val transferOrderService: TransferOrderService
) {

    private val log = LoggerFactory.getLogger(TransferShipmentConsumer::class.java)

    @KafkaListener(topics = ["ShipmentCompleted"], groupId = GROUP_ID)
    fun onShipmentCompleted(event: ShipmentCompleted) {
        val transferCodes = mutableSetOf<String>()
        event.payload.boxes.forEach { boxPayload ->
            try {
                boxService.markDelivered(boxPayload.boxCode)
                transferCodes += boxPayload.transferOrderCode
            } catch (e: Exception) {
                log.warn("标记箱签收失败（继续处理其他箱）: boxCode=${boxPayload.boxCode}, ${e.message}")
            }
        }
        transferCodes.forEach { transferOrderService.refreshStatus(it) }
    }

    private companion object {
        const val GROUP_ID = "waves-transfer"
    }
}
