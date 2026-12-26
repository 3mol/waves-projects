package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal

/**
 * 外部平台商品同步事件（`waves-order-sync` 发布，`waves-goods` 消费幂等 Upsert）。
 * Topic = `PlatformProductSynced`，Key = `$shopCode:$platformSku`。
 */
class PlatformProductSynced(
    override val aggregateId: String,
    override val payload: PlatformProductSyncedPayload,
) : DomainEvent<String, PlatformProductSyncedPayload>()

data class PlatformProductSyncedPayload(
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val externalProductId: String,
    val externalVariantId: String,
    val platformSku: String,
    val title: String,
    val variantTitle: String? = null,
    val externalStatus: String,
    val currencyCode: String? = null,
    val listPrice: BigDecimal? = null,
    val sourceDocumentId: Long? = null,
)
