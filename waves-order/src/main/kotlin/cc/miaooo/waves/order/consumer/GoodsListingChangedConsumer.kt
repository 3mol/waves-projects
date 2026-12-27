package cc.miaooo.waves.order.consumer

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.order.service.SalesOrderService
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 复用既有 `GoodsListingChanged` 事件，自动回填并解锁本店 `ABNORMAL(SKU_UNMATCHED)` 异常订单。
 */
@Component
class GoodsListingChangedConsumer(
    private val salesOrderService: SalesOrderService,
) {

    @KafkaListener(topics = ["GoodsListingChanged"], groupId = GROUP_ID)
    fun onGoodsListingChanged(event: GoodsListingChanged) {
        val p = event.payload
        val relatedSku = p.relatedSkuCode?.trim().orEmpty()
        if (p.salesStatus != SalesStatus.ON_SALE || relatedSku.isEmpty()) {
            return
        }
        salesOrderService.handleGoodsListingAvailable(
            shopCode = p.shopCode,
            platformSku = p.platformSku,
            relatedSkuCode = relatedSku,
        )
    }

    private companion object {
        const val GROUP_ID = "waves-order"
    }
}
