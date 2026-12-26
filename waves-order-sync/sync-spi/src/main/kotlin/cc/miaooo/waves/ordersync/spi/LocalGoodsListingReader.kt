package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform

data class ListingEntry(
    val platformSku: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
)

/**
 * 本地商品刊登只读镜像端口（由 `sync-app` 消费 Kafka `GoodsListingChanged` 维护，彻底替代 `goods-client` Feign）。
 */
interface LocalGoodsListingReader {
    fun listOnSaleListings(): List<ListingEntry>
}
