package cc.miaooo.waves.goods.publish

import cc.miaooo.waves.common.event.GoodsPublishCompleted
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 消费 `GoodsPublishCompleted` 回调，更新 SPU 刊登状态、步骤日志并幂等同步 SKU 级 `goods`。
 */
@Component
class GoodsPublishCompletedConsumer(
    private val spuPublishService: SpuPublishService,
) {

    @KafkaListener(topics = ["GoodsPublishCompleted"], groupId = GROUP_ID)
    fun onPublishCompleted(event: GoodsPublishCompleted) {
        spuPublishService.handlePublishCompleted(event)
    }

    private companion object {
        const val GROUP_ID = "waves-goods"
    }
}
