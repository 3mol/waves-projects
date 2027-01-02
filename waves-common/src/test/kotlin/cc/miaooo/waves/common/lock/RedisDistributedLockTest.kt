package cc.miaooo.waves.common.lock

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import org.springframework.data.redis.core.script.RedisScript
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

class RedisDistributedLockTest {

    @Suppress("UNCHECKED_CAST")
    private fun providerOf(template: StringRedisTemplate?): ObjectProvider<StringRedisTemplate> {
        val provider = mock(ObjectProvider::class.java) as ObjectProvider<StringRedisTemplate>
        `when`(provider.ifAvailable).thenReturn(template)
        return provider
    }

    @Suppress("UNCHECKED_CAST")
    private fun mockRedis(): Pair<StringRedisTemplate, ValueOperations<String, String>> {
        val redis = mock(StringRedisTemplate::class.java)
        val valueOps = mock(ValueOperations::class.java) as ValueOperations<String, String>
        `when`(redis.opsForValue()).thenReturn(valueOps)
        return redis to valueOps
    }

    @Test
    fun `single key acquires with SET NX PX and unlocks with lua token script`() {
        val (redis, valueOps) = mockRedis()
        `when`(valueOps.setIfAbsent(eq("waves:lock:job:sync"), anyString(), eq(Duration.ofSeconds(30))))
            .thenReturn(true)
        `when`(redis.execute(eq(RedisDistributedLock.UNLOCK_SCRIPT), eq(listOf("waves:lock:job:sync")), anyString()))
            .thenReturn(1L)

        val lock = RedisDistributedLock(providerOf(redis), WavesDistributedLockProperties(renewEnabled = false))
        val res = lock.withLock("job:sync", Duration.ofSeconds(30)) { "done" }

        assertThat(res).isEqualTo(LockExecutionResult.Executed("done"))
        verify(valueOps).setIfAbsent(eq("waves:lock:job:sync"), anyString(), eq(Duration.ofSeconds(30)))
        verify(redis).execute(eq(RedisDistributedLock.UNLOCK_SCRIPT), eq(listOf("waves:lock:job:sync")), anyString())
        lock.destroy()
    }

    @Test
    fun `multi key acquires sorted order and rolls back acquired keys in reverse order on conflict`() {
        val (redis, valueOps) = mockRedis()
        `when`(valueOps.setIfAbsent(eq("waves:lock:doc:A"), anyString(), eq(Duration.ofSeconds(10))))
            .thenReturn(true)
        `when`(valueOps.setIfAbsent(eq("waves:lock:doc:B"), anyString(), eq(Duration.ofSeconds(10))))
            .thenReturn(true)
        `when`(valueOps.setIfAbsent(eq("waves:lock:doc:C"), anyString(), eq(Duration.ofSeconds(10))))
            .thenReturn(false)
        `when`(redis.execute(eq(RedisDistributedLock.UNLOCK_SCRIPT), anyList(), anyString())).thenReturn(1L)

        val lock = RedisDistributedLock(providerOf(redis), WavesDistributedLockProperties(renewEnabled = false))
        val handle = lock.tryLockAll(listOf("doc:C", "doc:A", "doc:B", "doc:A"), Duration.ofSeconds(10))

        assertThat(handle).isNull()

        val order = inOrder(valueOps, redis)
        order.verify(valueOps).setIfAbsent(eq("waves:lock:doc:A"), anyString(), eq(Duration.ofSeconds(10)))
        order.verify(valueOps).setIfAbsent(eq("waves:lock:doc:B"), anyString(), eq(Duration.ofSeconds(10)))
        order.verify(valueOps).setIfAbsent(eq("waves:lock:doc:C"), anyString(), eq(Duration.ofSeconds(10)))
        order.verify(redis).execute(eq(RedisDistributedLock.UNLOCK_SCRIPT), eq(listOf("waves:lock:doc:B")), anyString())
        order.verify(redis).execute(eq(RedisDistributedLock.UNLOCK_SCRIPT), eq(listOf("waves:lock:doc:A")), anyString())
        lock.destroy()
    }

    @Test
    fun `waitTimeout retries until batch succeeds`() {
        val (redis, valueOps) = mockRedis()
        val attempts = AtomicInteger(0)
        `when`(valueOps.setIfAbsent(eq("waves:lock:doc:1"), anyString(), eq(Duration.ofSeconds(10))))
            .thenAnswer { attempts.incrementAndGet() >= 2 }
        `when`(redis.execute(eq(RedisDistributedLock.UNLOCK_SCRIPT), eq(listOf("waves:lock:doc:1")), anyString()))
            .thenReturn(1L)

        val lock = RedisDistributedLock(
            providerOf(redis),
            WavesDistributedLockProperties(renewEnabled = false, retryMinDelayMs = 5L, retryMaxDelayMs = 10L),
        )
        val res = lock.withLock("doc:1", Duration.ofSeconds(10), waitTimeout = Duration.ofMillis(200)) { "ok" }

        assertThat(res).isEqualTo(LockExecutionResult.Executed("ok"))
        assertThat(attempts.get()).isGreaterThanOrEqualTo(2)
        lock.destroy()
    }

    @Test
    fun `watchdog renews lock lease while held and cancels on unlock`() {
        val (redis, valueOps) = mockRedis()
        `when`(valueOps.setIfAbsent(eq("waves:lock:reconcile:full"), anyString(), eq(Duration.ofMillis(1500))))
            .thenReturn(true)
        `when`(
            redis.execute(
                eq(RedisDistributedLock.RENEW_SCRIPT),
                eq(listOf("waves:lock:reconcile:full")),
                anyString(),
                eq("1500"),
            ),
        ).thenReturn(1L)
        `when`(
            redis.execute(
                eq(RedisDistributedLock.UNLOCK_SCRIPT),
                eq(listOf("waves:lock:reconcile:full")),
                anyString(),
            ),
        ).thenReturn(1L)

        val lock = RedisDistributedLock(
            providerOf(redis),
            WavesDistributedLockProperties(renewEnabled = true),
        )
        lock.withLock(
            key = "reconcile:full",
            ttl = Duration.ofMillis(1500),
            maxHold = Duration.ofSeconds(10),
        ) {
            Thread.sleep(700L)
        }

        verify(redis, org.mockito.Mockito.atLeastOnce()).execute(
            eq(RedisDistributedLock.RENEW_SCRIPT),
            eq(listOf("waves:lock:reconcile:full")),
            anyString(),
            eq("1500"),
        )
        verify(redis).execute(
            eq(RedisDistributedLock.UNLOCK_SCRIPT),
            eq(listOf("waves:lock:reconcile:full")),
            anyString(),
        )
        lock.destroy()
    }

    @Test
    fun `scheduled lock checks cadence key, writes cooldown on success, skips write on failure`() {
        val (redis, valueOps) = mockRedis()
        val key = "waves:lock:connector:sync:orders:medusa:S1"
        val cadenceKey = "$key:cadence"

        `when`(redis.hasKey(cadenceKey)).thenReturn(true)
        val lock = RedisDistributedLock(providerOf(redis), WavesDistributedLockProperties(renewEnabled = false))
        val skipped = lock.withScheduledLock(
            key = "connector:sync:orders:medusa:S1",
            ttl = Duration.ofSeconds(60),
            cadenceCooldown = Duration.ofSeconds(12),
        ) { "nope" }
        assertThat(skipped).isEqualTo(LockExecutionResult.Skipped(LockSkipReason.CADENCE_COOLDOWN))
        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration::class.java))

        // Not in cooldown, action throws -> must NOT write cadence key
        `when`(redis.hasKey(cadenceKey)).thenReturn(false)
        `when`(valueOps.setIfAbsent(eq(key), anyString(), eq(Duration.ofSeconds(60)))).thenReturn(true)
        `when`(redis.execute(eq(RedisDistributedLock.UNLOCK_SCRIPT), eq(listOf(key)), anyString())).thenReturn(1L)

        assertThatThrownBy {
            lock.withScheduledLock(
                key = "connector:sync:orders:medusa:S1",
                ttl = Duration.ofSeconds(60),
                cadenceCooldown = Duration.ofSeconds(12),
            ) {
                throw RuntimeException("pull error")
            }
        }.isInstanceOf(RuntimeException::class.java)
        verify(valueOps, never()).set(eq(cadenceKey), anyString(), any(Duration::class.java))

        // Action succeeds -> writes cadence key
        val ok = lock.withScheduledLock(
            key = "connector:sync:orders:medusa:S1",
            ttl = Duration.ofSeconds(60),
            cadenceCooldown = Duration.ofSeconds(12),
        ) { 99 }
        assertThat(ok).isEqualTo(LockExecutionResult.Executed(99))
        verify(valueOps, times(1)).set(eq(cadenceKey), anyString(), eq(Duration.ofSeconds(12)))
        lock.destroy()
    }

    @Test
    fun `redis failure obeys FAIL_CLOSED and FAIL_OPEN policies with metrics`() {
        val (redis, valueOps) = mockRedis()
        `when`(valueOps.setIfAbsent(anyString(), anyString(), any(Duration::class.java)))
            .thenThrow(RuntimeException("redis down"))

        val registry = SimpleMeterRegistry()
        val closedLock = RedisDistributedLock(
            providerOf(redis),
            WavesDistributedLockProperties(failPolicy = LockFailPolicy.FAIL_CLOSED, renewEnabled = false),
            meterRegistry = registry,
        )
        val closedResult = closedLock.withLock("supply-chain:reconcile:full", Duration.ofSeconds(30)) { "x" }
        assertThat(closedResult).isInstanceOf(LockExecutionResult.Skipped::class.java)
        assertThat((closedResult as LockExecutionResult.Skipped).reason).isEqualTo(LockSkipReason.BACKEND_ERROR)
        assertThat(
            registry.counter(
                "waves_distributed_lock_attempts_total",
                "backend", "redis",
                "lock", "supply-chain:reconcile:full",
                "outcome", "error",
            ).count(),
        ).isEqualTo(1.0)

        val openLock = RedisDistributedLock(
            providerOf(redis),
            WavesDistributedLockProperties(failPolicy = LockFailPolicy.FAIL_OPEN, renewEnabled = false),
            meterRegistry = registry,
        )
        val openResult = openLock.withLock("supply-chain:reconcile:full", Duration.ofSeconds(30)) { "fallback" }
        assertThat(openResult).isEqualTo(LockExecutionResult.Executed("fallback"))
        assertThat(
            registry.counter(
                "waves_distributed_lock_attempts_total",
                "backend", "redis",
                "lock", "supply-chain:reconcile:full",
                "outcome", "fail_open",
            ).count(),
        ).isEqualTo(1.0)

        // Ensure unused script type import isn't flagged
        val script: RedisScript<Long> = RedisDistributedLock.UNLOCK_SCRIPT
        assertThat(script.resultType).isEqualTo(Long::class.java)

        closedLock.destroy()
        openLock.destroy()
    }
}
