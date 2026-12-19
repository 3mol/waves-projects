package cc.miaooo.waves.stats.controller

import cc.miaooo.waves.stats.cache.StatsReadCache
import cc.miaooo.waves.stats.repository.inmemory.InMemoryStatsFactJournalRepository
import cc.miaooo.waves.stats.security.StatsPermission
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.beans.factory.ObjectProvider
import org.springframework.data.redis.core.StringRedisTemplate

class StatsStatusControllerTest {

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `status endpoint returns service info and permission codes match convention`() {
        val provider = mock(ObjectProvider::class.java) as ObjectProvider<StringRedisTemplate>
        val cache = StatsReadCache(provider, jacksonObjectMapper(), false, 20L, 900L)
        val controller = StatsStatusController(InMemoryStatsFactJournalRepository(), cache)

        val resp = controller.status()
        assertEquals(200, resp.code)
        assertEquals("waves-stats", resp.data?.service)
        assertEquals(0L, resp.data?.journalCount)
        assertFalse(resp.data?.cacheEnabled ?: true)
        assertEquals("stats:dashboard:read", StatsPermission.DASHBOARD_READ.code)
        assertEquals("stats:admin:write", StatsPermission.ADMIN_WRITE.code)
    }
}
