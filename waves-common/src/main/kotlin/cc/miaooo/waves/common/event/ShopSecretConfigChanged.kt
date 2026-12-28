package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.ShopSecretConfig
import java.time.LocalDateTime

/**
 * 店铺授权与多态凭证变更事件（`waves-base` 发布，`waves-order-sync` 消费并更新本地凭证镜像）。
 * Topic = `ShopSecretConfigChanged`，Key = `shopCode`。
 */
class ShopSecretConfigChanged(
    override val aggregateId: String,
    override val payload: ShopSecretConfigChangedPayload,
) : DomainEvent<String, ShopSecretConfigChangedPayload>()

data class ShopSecretConfigChangedPayload(
    val shopCode: String,
    val shopName: String,
    val salesPlatform: SalesPlatform,
    val status: Int,
    val secretConfig: ShopSecretConfig = ShopSecretConfig(),
    val changedAt: LocalDateTime = LocalDateTime.now(),
)
