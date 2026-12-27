package cc.miaooo.waves.ordersync.listing

import cc.miaooo.waves.common.event.GoodsListingChanged
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 消费 `GoodsListingChanged` 维护本地刊登只读镜像，使 `waves-order-sync` 与 `waves-goods` 完全通过 Kafka 解耦。
 */
@Component
class GoodsListingChangedConsumer(
    private val localGoodsListingService: LocalGoodsListingService,
) {

    @KafkaListener(topics = ["GoodsListingChanged"], groupId = GROUP_ID)
    fun onGoodsListingChanged(event: GoodsListingChanged) {
        localGoodsListingService.handleListingChanged(event)
    }

    private companion object {
        const val GROUP_ID = "waves-order-sync"
    }
}
