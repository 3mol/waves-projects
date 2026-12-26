package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.event.SalesOrderSkuMissing
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 消费 `SalesOrderSkuMissing` 事件，按 `(shopCode, platformSku)` 冷却防抖后定向补拉商品。
 */
@Component
class SalesOrderSkuMissingConsumer(
    private val productSyncService: ProductSyncService,
) {

    @KafkaListener(topics = ["SalesOrderSkuMissing"], groupId = GROUP_ID)
    fun onSkuMissing(event: SalesOrderSkuMissing) {
        val p = event.payload
        productSyncService.pullOnDemandBySkus(
            shopCode = p.shopCode,
            salesPlatform = p.salesPlatform,
            skus = p.missingPlatformSkus,
        )
    }

    private companion object {
        const val GROUP_ID = "waves-order-sync"
    }
}
