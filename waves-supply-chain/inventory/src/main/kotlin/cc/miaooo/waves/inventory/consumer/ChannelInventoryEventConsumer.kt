package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.InventoryAvailableChanged
import cc.miaooo.waves.inventory.service.ActiveShopProvider
import cc.miaooo.waves.inventory.service.ChannelRecalcTrigger
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class ChannelInventoryEventConsumer(
    private val recalcTrigger: ChannelRecalcTrigger,
    private val activeShopProvider: ActiveShopProvider? = null,
) {

    @KafkaListener(topics = ["InventoryAvailableChanged"], groupId = GROUP_ID)
    fun onInventoryAvailableChanged(event: InventoryAvailableChanged) {
        recalcTrigger.enqueueSku(
            skuCode = event.payload.skuCode,
            reason = ChannelRecalcTriggerReason.INVENTORY_CHANGED,
            referenceCode = event.payload.referenceCode,
        )
    }

    @KafkaListener(topics = ["GoodsListingChanged"], groupId = GROUP_ID)
    fun onGoodsListingChanged(event: GoodsListingChanged) {
        val payload = event.payload
        if (payload.shopCode.isNotBlank()) {
            activeShopProvider?.invalidate()
        }
        val ref = "${payload.shopCode}:${payload.platformSku}"
        val related = payload.relatedSkuCode?.trim()?.takeIf { it.isNotEmpty() }
        val previous = payload.previousRelatedSkuCode?.trim()?.takeIf { it.isNotEmpty() }
        val agg = event.aggregateId.trim()

        // 当 aggregateId 指向具体的关联产品 SKU 时按事件颗粒度精准入队；否则为关联的实体 SKU 集合入队，忽略未关联 SKU 的草稿刊登
        if (agg.isNotEmpty() && (agg == related || agg == previous)) {
            recalcTrigger.enqueueSku(
                skuCode = agg,
                reason = ChannelRecalcTriggerReason.GOODS_CHANGED,
                referenceCode = ref,
            )
            return
        }
        recalcTrigger.enqueueSkus(
            skuCodes = listOfNotNull(related, previous),
            reason = ChannelRecalcTriggerReason.GOODS_CHANGED,
            referenceCode = ref,
        )
    }

    private companion object {
        const val GROUP_ID = "waves-inventory"
    }
}
