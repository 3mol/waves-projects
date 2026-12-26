package cc.miaooo.waves.ordersync.publish

import cc.miaooo.waves.common.event.GoodsPublishRequested
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class GoodsPublishRequestedConsumer(
    private val productPublishService: ProductPublishService,
) {

    @KafkaListener(topics = ["GoodsPublishRequested"], groupId = GROUP_ID)
    fun onPublishRequested(event: GoodsPublishRequested) {
        productPublishService.handlePublishRequested(event)
    }

    private companion object {
        const val GROUP_ID = "waves-order-sync"
    }
}
