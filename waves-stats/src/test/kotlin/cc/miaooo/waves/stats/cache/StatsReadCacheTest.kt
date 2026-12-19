package cc.miaooo.waves.stats.cache

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import java.time.Duration

class StatsReadCacheTest {

    private val mapper = jacksonObjectMapper()

    @Suppress("UNCHECKED_CAST")
    private fun providerOf(template: StringRedisTemplate?): ObjectProvider<StringRedisTemplate> {
        val provider = mock(ObjectProvider::class.java) as ObjectProvider<StringRedisTemplate>
        `when`(provider.ifAvailable).thenReturn(template)
        return provider
    }

    @Test
    fun `disabled cache bypasses redis completely`() {
        val cache = StatsReadCache(providerOf(null), mapper, enabled = false, 20L, 900L)
        var loads = 0
        val res = cache.getOrLoad("overview", "a", true, object : TypeReference<Map<String, Int>>() {}) {
            loads++
            mapOf("v" to 1)
        }
        assertEquals(mapOf("v" to 1), res)
        assertEquals(1, loads)
        assertNull(cache.bumpVersion())
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `cache miss stores with realtime or historical TTL and cache hit skips loader`() {
        val redis = mock(StringRedisTemplate::class.java)
        val ops = mock(ValueOperations::class.java) as ValueOperations<String, String>
        `when`(redis.opsForValue()).thenReturn(ops)
        `when`(ops.get(StatsReadCache.VERSION_KEY)).thenReturn("3")
        `when`(ops.get("stats:v3:overview:today")).thenReturn(null)
        `when`(ops.get("stats:v3:overview:hist")).thenReturn("""{"v":99}""")
        `when`(ops.increment(StatsReadCache.VERSION_KEY)).thenReturn(4L)

        val cache = StatsReadCache(providerOf(redis), mapper, enabled = true, 20L, 900L)

        val loaded = cache.getOrLoad("overview", "today", true, object : TypeReference<Map<String, Int>>() {}) {
            mapOf("v" to 42)
        }
        assertEquals(mapOf("v" to 42), loaded)
        verify(ops).set("stats:v3:overview:today", """{"v":42}""", Duration.ofSeconds(20))

        var hitLoads = 0
        val hit = cache.getOrLoad("overview", "hist", false, object : TypeReference<Map<String, Int>>() {}) {
            hitLoads++
            mapOf("v" to 0)
        }
        assertEquals(mapOf("v" to 99), hit)
        assertEquals(0, hitLoads)
        assertEquals(4L, cache.bumpVersion())
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `redis failure degrades gracefully to loader`() {
        val redis = mock(StringRedisTemplate::class.java)
        val ops = mock(ValueOperations::class.java) as ValueOperations<String, String>
        `when`(redis.opsForValue()).thenReturn(ops)
        `when`(ops.get(StatsReadCache.VERSION_KEY)).thenThrow(RuntimeException("redis down"))
        `when`(ops.increment(StatsReadCache.VERSION_KEY)).thenThrow(RuntimeException("redis down"))

        val cache = StatsReadCache(providerOf(redis), mapper, enabled = true, 20L, 900L)
        val value = cache.getOrLoad("trends", "k", false, object : TypeReference<String>() {}) { "fallback" }
        assertEquals("fallback", value)
        assertNull(cache.bumpVersion())
    }
}
