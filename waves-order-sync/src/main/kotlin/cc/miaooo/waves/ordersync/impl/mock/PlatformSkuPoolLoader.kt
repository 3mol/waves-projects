package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.goods.client.GoodsFeignClient
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

data class ListingEntry(
    val platformSku: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
)

/**
 * Mock 同步器的平台刊登来源（含 `shopCode` 与 `salesPlatform`）。
 *
 * 优先级：
 * 1. [MockOrderProperties.skuPool] 配置非空 → 映射为 [MockOrderProperties.defaultShopCode] 下的模拟刊登；
 * 2. 否则通过 [GoodsFeignClient.listOnSaleGoods] 从 goods 服务拉取在售商品刊登，并用
 *    [AtomicReference] 缓存 [MockOrderProperties.skuRefreshMs] 毫秒。
 */
@Component
class PlatformSkuPoolLoader(
    private val goodsFeignClient: GoodsFeignClient,
    private val props: MockOrderProperties,
) {

    private val log = LoggerFactory.getLogger(PlatformSkuPoolLoader::class.java)
    private val cacheRef = AtomicReference(Cache(emptyList(), Instant.EPOCH))

    /** 当前在售平台刊登列表。goods 不可达且无缓存时返回空列表。 */
    fun listings(): List<ListingEntry> {
        if (props.skuPool.isNotEmpty()) {
            val shopCode = props.defaultShopCode.trim().uppercase().ifBlank { "WAVESSHOP" }
            val platform = props.platforms.firstOrNull() ?: SalesPlatform.INDEPENDENT
            return props.skuPool
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .map { ListingEntry(platformSku = it, shopCode = shopCode, salesPlatform = platform) }
        }
        val cached = cacheRef.get()
        val now = Instant.now()
        if (cached.entries.isNotEmpty() &&
            now.isBefore(cached.fetchedAt.plusMillis(props.skuRefreshMs))
        ) {
            return cached.entries
        }
        return refresh()?.let {
            cacheRef.set(Cache(it, now))
            it
        } ?: cached.entries
    }

    private fun refresh(): List<ListingEntry>? {
        return runCatching {
            val list = goodsFeignClient.listOnSaleGoods().unwrapOrThrow()
                .mapNotNull { goods ->
                    val sku = goods.platformSku.trim()
                    val shopCode = goods.shopCode.trim().uppercase()
                    val platform = runCatching {
                        SalesPlatform.valueOf(goods.salesPlatform.trim().uppercase())
                    }.getOrNull()
                    if (sku.isBlank() || shopCode.isBlank() || platform == null) {
                        null
                    } else {
                        ListingEntry(platformSku = sku, shopCode = shopCode, salesPlatform = platform)
                    }
                }
            log.info("platform listing pool refreshed from goods: size=${list.size}")
            list
        }.onFailure {
            log.warn("refresh platform listing pool from goods failed: ${it.message}")
        }.getOrNull()
    }

    private data class Cache(val entries: List<ListingEntry>, val fetchedAt: Instant)
}
