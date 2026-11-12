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
        val transferCodes = linkedSetOf<String>()
        var failure: Exception? = null
        event.payload.boxes.forEach { boxPayload ->
            // 先登记：无论本箱成败，所属调拨单都必须做一次状态评估
            transferCodes += boxPayload.transferOrderCode
            try {
                boxService.markDelivered(boxPayload.boxCode)
            } catch (e: Exception) {
                log.warn("标记箱签收失败: boxCode=${boxPayload.boxCode}", e)
                if (failure == null) failure = e
            }
        }
        transferCodes.forEach { transferOrderService.refreshStatus(it) }
        // 有箱失败时上抛：整条事件交给 DefaultErrorHandler 重试（markDelivered 幂等，
        // 已签收的箱重复标记无副作用）或最终进 DLT，避免与 inventory 消费组跨模块永久分歧
        failure?.let { throw it }
    }

    private companion object {
        const val GROUP_ID = "waves-transfer"
    }
}
