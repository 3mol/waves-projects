package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.ListingEntry
import cc.miaooo.waves.ordersync.spi.LocalGoodsListingReader
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * Mock 同步器的平台刊登来源（零 Feign / 零 HTTP）。
 *
 * 优先级：
 * 1. [MockOrderProperties.skuPool] 配置非空 → 映射为 [MockOrderProperties.defaultShopCode] 下的模拟刊登；
 * 2. 否则从本地刊登镜像端口 [LocalGoodsListingReader] 实时读取在售刊登（由 Kafka `GoodsListingChanged` 维护）。
 */
@Component
class PlatformSkuPoolLoader(
    private val listingReader: LocalGoodsListingReader,
    private val props: MockOrderProperties,
) {

    private val log = LoggerFactory.getLogger(PlatformSkuPoolLoader::class.java)

    fun listings(): List<ListingEntry> {
        if (props.skuPool.isNotEmpty()) {
            val shopCode = props.defaultShopCode.trim().uppercase().ifBlank { "WAVESSHOP" }
            val platform = props.platforms.firstOrNull() ?: SalesPlatform.INDEPENDENT
            return props.skuPool
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .map { ListingEntry(platformSku = it, shopCode = shopCode, salesPlatform = platform) }
        }
        return runCatching {
            listingReader.listOnSaleListings()
                .mapNotNull { entry ->
                    val sku = entry.platformSku.trim()
                    val shop = entry.shopCode.trim().uppercase()
                    if (sku.isBlank() || shop.isBlank()) {
                        null
                    } else {
                        ListingEntry(platformSku = sku, shopCode = shop, salesPlatform = entry.salesPlatform)
                    }
                }
        }.onFailure {
            log.warn("read local goods listings failed: {}", it.message)
        }.getOrDefault(emptyList())
    }
}
