package cc.miaooo.waves.goods.consumer

import cc.miaooo.waves.common.event.PlatformProductSynced
import cc.miaooo.waves.goods.service.GoodsService
import org.springframework.beans.factory.annotation.Value
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 消费 `PlatformProductSynced` 事件，幂等 Upsert 平台商品刊登。
 * 异常交由 `EventingConsumerAutoConfiguration` 统一重试 3 次后投递 `PlatformProductSynced-dlt`。
 */
@Component
class PlatformProductSyncedConsumer(
    private val goodsService: GoodsService,
    @Value("\${waves.goods.sync.auto-bind-sku:false}")
    private val autoBindSku: Boolean = false,
) {

    @KafkaListener(topics = ["PlatformProductSynced"], groupId = GROUP_ID)
    fun onPlatformProductSynced(event: PlatformProductSynced) {
        goodsService.upsertFromPlatformProduct(event.payload, autoBindSku = autoBindSku)
    }

    private companion object {
        const val GROUP_ID = "waves-goods"
    }
}
