package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal
import java.time.Instant

data class RawExternalProduct(
    val externalProductId: String,
    val externalUpdatedAt: Instant? = null,
    val rawPayloadJson: String,
    val statusHint: String? = null,
    val skuHints: List<String> = emptyList(),
)

data class ProductPullBatch(
    val documents: List<RawExternalProduct>,
    val nextCursor: SyncCursor? = null,
    val hasMore: Boolean = false,
)

/**
 * 规范化外部商品（按 Variant SKU 展开，1 个 Product 可映射 0..N 个 ExternalProduct）。
 */
data class ExternalProduct(
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val externalProductId: String,
    val externalVariantId: String,
    val platformSku: String,
    val title: String,
    val variantTitle: String? = null,
    val status: String,
    val currencyCode: String? = null,
    val listPrice: BigDecimal? = null,
    val attributes: Map<String, String> = emptyMap(),
    val externalInventoryMetaJson: String = "{}",
    val updatedAt: Instant? = null,
)

/**
 * 核心能力 SPI 1：获取外部平台商品（内置纯函数 `mapDocument` 供在线单事务与离线重放共用）。
 */
interface PlatformProductPuller : PlatformAdapterPort {
    override val shopCode: String
    val adapterKey: String
    val mapperVersion: Int

    fun pullProducts(cursor: SyncCursor?, limit: Int): ProductPullBatch

    fun pullProductsBySkus(skus: Set<String>): List<RawExternalProduct> = emptyList()

    fun mapDocument(shopCode: String, rawPayloadJson: String): List<ExternalProduct>
}
