package cc.miaooo.waves.stats.cache

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * 分层版本化 Redis 读缓存：
 * - `in-memory` 或 Redis 不可用时自动无感降级直查仓储，绝不影响主查询可用性；
 * - Key 规范：`stats:v{version}:{endpoint}:{paramsKey}`；
 * - 含当日实时区间采用短 TTL（默认 20s），纯历史区间采用长 TTL（默认 15m）；
 * - `bumpVersion()` 通过 `INCR stats:cache:version` 实现 O(1) 逻辑全量失效。
 */
@Component
class StatsReadCache(
    private val redisTemplateProvider: ObjectProvider<StringRedisTemplate>,
    private val objectMapper: ObjectMapper,
    @Value("\${waves.stats.cache.enabled:false}") val enabled: Boolean,
    @Value("\${waves.stats.cache.realtime-ttl-seconds:20}") private val realtimeTtlSeconds: Long,
    @Value("\${waves.stats.cache.historical-ttl-seconds:900}") private val historicalTtlSeconds: Long,
) {
    private val log = LoggerFactory.getLogger(StatsReadCache::class.java)

    fun <T> getOrLoad(
        endpoint: String,
        paramsKey: String,
        includesToday: Boolean,
        typeRef: TypeReference<T>,
        loader: () -> T,
    ): T {
        val redis = if (enabled) redisTemplateProvider.ifAvailable else null
        if (redis == null) {
            return loader()
        }
        val key = try {
            val version = redis.opsForValue().get(VERSION_KEY)?.toLongOrNull() ?: 1L
            "stats:v$version:$endpoint:$paramsKey"
        } catch (ex: Exception) {
            log.warn("读取统计缓存版本号失败，降级直查: {}", ex.message)
            return loader()
        }

        try {
            val cached = redis.opsForValue().get(key)
            if (cached != null) {
                return objectMapper.readValue(cached, typeRef)
            }
        } catch (ex: Exception) {
            log.warn("读取统计缓存失败，降级直查 key={}: {}", key, ex.message)
        }

        val loaded = loader()
        try {
            val ttl = Duration.ofSeconds(if (includesToday) realtimeTtlSeconds else historicalTtlSeconds)
            redis.opsForValue().set(key, objectMapper.writeValueAsString(loaded), ttl)
        } catch (ex: Exception) {
            log.warn("写入统计缓存失败 key={}: {}", key, ex.message)
        }
        return loaded
    }

    fun bumpVersion(): Long? {
        val redis = if (enabled) redisTemplateProvider.ifAvailable else null
        if (redis == null) return null
        return try {
            redis.opsForValue().increment(VERSION_KEY)
        } catch (ex: Exception) {
            log.warn("递增统计缓存版本号失败: {}", ex.message)
            null
        }
    }

    companion object {
        const val VERSION_KEY = "stats:cache:version"
    }
}
