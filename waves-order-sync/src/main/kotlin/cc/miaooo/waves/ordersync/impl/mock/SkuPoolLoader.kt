package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.goods.client.GoodsFeignClient
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * Mock 同步器的 SKU 来源。
 *
 * 优先级：
 * 1. [MockOrderProperties.skuPool] 配置非空 → 直接用配置（便于压测固定 SKU 集）。
 * 2. 否则通过 [GoodsFeignClient] 从 goods 服务拉取，并用 [AtomicReference] 缓存
 *    [MockOrderProperties.skuRefreshMs] 毫秒，避免每轮拉单都打 goods。
 *
 * goods 服务不可达时返回上一次成功缓存（若有），保证 Mock 同步器本身不被下游拖死。
 */
@Component
class SkuPoolLoader(
    private val goodsFeignClient: GoodsFeignClient,
    private val props: MockOrderProperties,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val cacheRef = AtomicReference(Cache(emptyList(), Instant.EPOCH))

    /** 当前可用的 SKU 编码列表。goods 不可达且无缓存时返回空列表（调用方需处理）。 */
    fun skus(): List<String> {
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
            val resp = goodsFeignClient.listSkus()
            val list = resp.data.orEmpty().map { it.skuCode }.filter { it.isNotBlank() }
            log.info("sku pool refreshed from goods: size=${list.size}")
            list
        }.onFailure {
            log.warn("refresh sku pool from goods failed: ${it.message}")
        }.getOrNull()
    }

    private data class Cache(val skus: List<String>, val fetchedAt: Instant)
}
