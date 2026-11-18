package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.transfer.entity.Box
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
        val deliveredByOrder = linkedMapOf<String, MutableList<Box>>()
        var failure: Exception? = null
        event.payload.boxes.forEach { boxPayload ->
            try {
                val box = boxService.markDelivered(boxPayload.boxCode)
                deliveredByOrder.getOrPut(box.transferOrderCode) { mutableListOf() } += box
            } catch (e: Exception) {
                log.warn("标记箱签收失败: boxCode=${boxPayload.boxCode}", e)
                if (failure == null) failure = e
            }
        }
        // 箱签收后经聚合命令 applyDelivered 推进数量与状态（全部箱签收 → COMPLETED + TransferCompleted）
        deliveredByOrder.forEach { (orderCode, boxes) ->
            val shipmentCode = boxes.firstNotNullOfOrNull { it.shipmentCode } ?: return@forEach
            runCatching { transferOrderService.applyShipmentDelivered(shipmentCode, mapOf(orderCode to boxes)) }
                .onFailure { log.warn("调拨单签收回写失败: transferOrderCode={}", orderCode, it) }
        }
        // 有箱失败时上抛：整条事件交给 DefaultErrorHandler 重试（markDelivered 幂等）或最终进 DLT
        failure?.let { throw it }
    }

    private companion object {
        const val GROUP_ID = "waves-transfer"
    }
}
