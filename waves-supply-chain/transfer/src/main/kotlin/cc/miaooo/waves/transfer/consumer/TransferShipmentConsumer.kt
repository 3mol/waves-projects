package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.transfer.service.TransferFulfillmentService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * ShipmentCompleted 消费（#44 履约链）：按 boxCode 定位履约 → applyBoxesDelivered（幂等）→
 * 发布 TransferFulfillmentDelivered → 调拨单消费器 applyDelivered 推进数量与状态。
 * 失败不吞异常：交 DefaultErrorHandler 重试（幂等）或进 DLT。
 */
@Component
class TransferShipmentConsumer(
    private val transferFulfillmentService: TransferFulfillmentService,
) {

    private val log = LoggerFactory.getLogger(TransferShipmentConsumer::class.java)

    @KafkaListener(topics = ["ShipmentCompleted"], groupId = GROUP_ID)
    fun onShipmentCompleted(event: ShipmentCompleted) {
        val boxCodes = event.payload.boxes.map { it.boxCode }
        runCatching { transferFulfillmentService.applyShipmentCompleted(boxCodes) }
            .onFailure {
                log.error("履约签收回写失败: shipmentCode=${event.payload.shipmentCode}", it)
                throw it
            }
    }

    private companion object {
        const val GROUP_ID = "waves-transfer"
    }
}
