package cc.miaooo.waves.ordersync.secret

import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 消费 `ShopSecretConfigChanged` 维护本地店铺凭证镜像，保持 `waves-order-sync` 与 `waves-base` 异步解耦。
 */
@Component
class ShopSecretConfigChangedConsumer(
    private val localShopSecretConfigService: LocalShopSecretConfigService,
) {

    @KafkaListener(topics = ["ShopSecretConfigChanged"], groupId = GROUP_ID)
    fun onShopSecretConfigChanged(event: ShopSecretConfigChanged) {
        localShopSecretConfigService.handleSecretConfigChanged(event)
    }

    private companion object {
        const val GROUP_ID = "waves-order-sync"
    }
}
