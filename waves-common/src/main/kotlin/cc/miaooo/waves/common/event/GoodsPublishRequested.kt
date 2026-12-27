package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal

/**
 * SPU 维度商品刊登请求事件（`waves-goods` 经 Outbox 发布，`waves-order-sync` 消费并推送至外部平台）。
 * Topic = `GoodsPublishRequested`，Key = `$shopCode:$spuCode`。
 */
class GoodsPublishRequested(
    override val aggregateId: String,
    override val payload: GoodsPublishRequestedPayload,
) : DomainEvent<String, GoodsPublishRequestedPayload>()

data class PublishOptionPayload(
    val title: String,
    val values: List<String>,
)

data class PublishPricePayload(
    val currencyCode: String,
    val amount: BigDecimal,
)

data class PublishChannelConfigPayload(
    val salesChannelIds: List<String> = emptyList(),
    val shippingProfileId: String? = null,
    val categoryIds: List<String> = emptyList(),
    val discountable: Boolean = true,
    val weight: BigDecimal? = null,
    val length: BigDecimal? = null,
    val width: BigDecimal? = null,
    val height: BigDecimal? = null,
    val originCountry: String? = null,
    val hsCode: String? = null,
    val material: String? = null,
)

data class PublishVariantPayload(
    val skuCode: String,
    val platformSku: String,
    val variantTitle: String,
    val options: Map<String, String> = emptyMap(),
    val prices: List<PublishPricePayload> = emptyList(),
    val allowBackorder: Boolean = false,
    val barcode: String? = null,
    val existingExternalVariantId: String? = null,
)

data class GoodsPublishRequestedPayload(
    val publishRequestId: String,
    val listingId: Long,
    val spuCode: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val action: PublishAction,
    val targetStatus: String,
    val existingExternalProductId: String? = null,
    val title: String,
    val subtitle: String? = null,
    val handle: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val imageUrls: List<String> = emptyList(),
    val options: List<PublishOptionPayload> = emptyList(),
    val channelConfig: PublishChannelConfigPayload = PublishChannelConfigPayload(),
    val variants: List<PublishVariantPayload> = emptyList(),
)
