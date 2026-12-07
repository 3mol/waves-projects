package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.GoodsListingChangeType
import cc.miaooo.waves.common.enum.SalesStatus

/**
 * 商品刊登变更事件（`waves-goods` 发布，`waves-inventory` 消费入防抖队列）。
 * Topic = `GoodsListingChanged`，Key = `relatedSkuCode ?: previousRelatedSkuCode ?: platformSku`。
 */
class GoodsListingChanged(
    override val aggregateId: String,
    override val payload: GoodsListingChangedPayload,
) : DomainEvent<String, GoodsListingChangedPayload>()

data class GoodsListingChangedPayload(
    val goodsId: Long?,
    val shopCode: String,
    val platformSku: String,
    val salesPlatform: String,
    val salesStatus: SalesStatus,
    val relatedSkuCode: String?,
    val previousRelatedSkuCode: String? = null,
    val changeType: GoodsListingChangeType,
)
