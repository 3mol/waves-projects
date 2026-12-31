package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.base.client.BaseShopFeignClient
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

interface ActiveShopProvider {
    /**
     * 返回当前启用店铺编码集合；返回 null 表示未启用店铺状态过滤（放行全部店铺）。
     */
    fun getActiveShopCodes(): Set<String>?

    /**
     * 主动令缓存过期，强制下次查询向 `waves-base` 刷新（仍保留旧快照作降级兜底）。
     */
    fun invalidate() {}
}

object NoOpActiveShopProvider : ActiveShopProvider {
    override fun getActiveShopCodes(): Set<String>? = null
}

@Component
class FeignActiveShopProvider(
    private val baseShopFeignClient: BaseShopFeignClient,
    private val properties: ChannelInventoryProperties,
    private val validationEnabled: Boolean,
    private val clock: Clock = Clock.systemUTC(),
) : ActiveShopProvider {

    @Autowired
    constructor(
        baseShopFeignClient: BaseShopFeignClient,
        properties: ChannelInventoryProperties,
        @Value("\${waves.base.validation.enabled:false}")
        validationEnabled: Boolean,
    ) : this(baseShopFeignClient, properties, validationEnabled, Clock.systemUTC())

    private val log = LoggerFactory.getLogger(javaClass)
    private val lock = ReentrantLock()

    @Volatile
    private var cachedShopCodes: Set<String>? = null

    @Volatile
    private var cachedExpiresAtMillis: Long = Long.MIN_VALUE

    override fun invalidate() {
        lock.withLock {
            cachedExpiresAtMillis = Long.MIN_VALUE
        }
    }

    override fun getActiveShopCodes(): Set<String>? {
        if (!validationEnabled) return null
        val nowMillis = clock.millis()
        val ttl = properties.activeShopCacheTtlMs.coerceAtLeast(0L)
        val snapshot = cachedShopCodes
        if (snapshot != null && nowMillis < cachedExpiresAtMillis) {
            return snapshot
        }
        return lock.withLock {
            val rechecked = cachedShopCodes
            val lockedNow = clock.millis()
            if (rechecked != null && lockedNow < cachedExpiresAtMillis) {
                return@withLock rechecked
            }
            try {
                val activeCodes = baseShopFeignClient.listActiveShops()
                    .unwrapOrThrow()
                    .map { it.shopCode.trim().uppercase() }
                    .filter { it.isNotEmpty() }
                    .toSet()
                cachedShopCodes = activeCodes
                cachedExpiresAtMillis = if (ttl > 0L) lockedNow + ttl else Long.MIN_VALUE
                activeCodes
            } catch (ex: Exception) {
                if (rechecked != null) {
                    log.warn("刷新活跃店铺缓存失败，降级沿用旧缓存(size={}): {}", rechecked.size, ex.message)
                    rechecked
                } else {
                    throw ex
                }
            }
        }
    }
}
