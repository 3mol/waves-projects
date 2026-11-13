package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.goods.client.GoodsFeignClient
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * Mock 同步器的平台 SKU 来源。
 *
 * 优先级：
 * 1. [MockOrderProperties.skuPool] 配置非空 → 直接用配置（便于压测固定平台 SKU 集）。
 * 2. 否则通过 [GoodsFeignClient.listOnSaleGoods] 从 goods 服务拉取在售平台 SKU，并用
 *    [AtomicReference] 缓存 [MockOrderProperties.skuRefreshMs] 毫秒，避免每轮拉单都打 goods。
 *
 * goods 服务不可达时返回上一次成功缓存（如有），保证 Mock 同步器本身不被下游拖死。
 *
 * 注意：goods 服务保证 ON_SALE 状态的平台 SKU 都已关联产品 SKU（relatedSkuCode 非空），
 * 所以这里不需要再过滤——所有拉到的平台 SKU 都能被订单服务解析成可履约的产品 SKU。
 */
@Component
class PlatformSkuPoolLoader(
    private val goodsFeignClient: GoodsFeignClient,
    private val props: MockOrderProperties,
) {

    private val log = LoggerFactory.getLogger(PlatformSkuPoolLoader::class.java)
    private val cacheRef = AtomicReference(Cache(emptyList(), Instant.EPOCH))

    /** 当前在售平台 SKU 编码列表。goods 不可达且无缓存时返回空列表（调用方需处理）。 */
    fun platformSkus(): List<String> {
        if (props.skuPool.isNotEmpty()) return props.skuPool
        val cached = cacheRef.get()
        val now = Instant.now()
        if (cached.skus.isNotEmpty() &&
            now.isBefore(cached.fetchedAt.plusMillis(props.skuRefreshMs))
        ) {
            return cached.skus
        }
        return refresh()?.let {
            cacheRef.set(Cache(it, now))
            it
        } ?: cached.skus
    }

    private fun refresh(): List<String>? {
        return runCatching {
            // unwrapOrThrow：上游业务失败（code!=200）时抛错走 warn + 保留旧缓存，
            // 避免失败响应的空 data 被当成「在售 SKU 为空」刷进缓存
            val list = goodsFeignClient.listOnSaleGoods().unwrapOrThrow()
                .map { it.platformSku }.filter { it.isNotBlank() }
            log.info("platform sku pool refreshed from goods: size=${list.size}")
            list
        }.onFailure {
            log.warn("refresh platform sku pool from goods failed: ${it.message}")
        }.getOrNull()
    }

    private data class Cache(val skus: List<String>, val fetchedAt: Instant)
}
