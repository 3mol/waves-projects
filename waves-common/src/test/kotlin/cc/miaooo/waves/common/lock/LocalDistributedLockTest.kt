package cc.miaooo.waves.common.lock

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LocalDistributedLockTest {

    private class MutableClock(private var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = now
        fun advance(duration: Duration) {
            now = now.plus(duration)
        }
    }

    @Test
    fun `single key mutual exclusion and re-acquire after unlock`() {
        val lock = LocalDistributedLock()
        val first = lock.tryLock("job:a", Duration.ofSeconds(10))
        assertThat(first).isNotNull()

        val contended = lock.tryLock("job:a", Duration.ofSeconds(10))
        assertThat(contended).isNull()

        first!!.unlock()
        first.unlock() // idempotent

        val reacquired = lock.tryLock("job:a", Duration.ofSeconds(10))
        assertThat(reacquired).isNotNull()
        reacquired!!.close()
    }

    @Test
    fun `multi key lock deduplicates, sorts, and rolls back on partial conflict`() {
        val lock = LocalDistributedLock()
        val holder = lock.tryLock("order:SO-002", Duration.ofSeconds(10))
        assertThat(holder).isNotNull()

        val batch = lock.tryLockAll(
            listOf("order:SO-003", "order:SO-001", "order:SO-002", "order:SO-001"),
            Duration.ofSeconds(10),
        )
        assertThat(batch).isNull()

        // SO-001 and SO-003 must NOT remain locked after rollback
        val probe = lock.tryLockAll(listOf("order:SO-003", "order:SO-001"), Duration.ofSeconds(10))
        assertThat(probe).isNotNull()
        assertThat(probe!!.keys).containsExactly("order:SO-001", "order:SO-003")

        probe.unlock()
        holder!!.unlock()
    }

    @Test
    fun `withResourceLocks normalizes ids and avoids deadlock under reversed order`() {
        val lock = LocalDistributedLock()
        val pool = Executors.newFixedThreadPool(2)
        val start = CountDownLatch(1)
        val completed = AtomicInteger(0)

        val tasks = listOf(
            listOf("SO-3", "SO-1", "SO-2", " ", "SO-2"),
            listOf("SO-2", "SO-3", "SO-1"),
        )
        val futures = tasks.map { ids ->
            pool.submit(
                java.util.concurrent.Callable {
                    start.await()
                    lock.withResourceLocks(
                        namespace = "trade:order",
                        resourceIds = ids,
                        ttl = Duration.ofSeconds(5),
                        waitTimeout = Duration.ofSeconds(2),
                    ) {
                        Thread.sleep(30)
                        completed.incrementAndGet()
                    }
                },
            )
        }
        start.countDown()
        val results = futures.map { it.get(5, TimeUnit.SECONDS) }
        pool.shutdownNow()

        assertThat(results).allMatch { it is LockExecutionResult.Executed<*> }
        assertThat(completed.get()).isEqualTo(2)
    }

    @Test
    fun `waitTimeout returns null after waiting when lock remains held`() {
        val lock = LocalDistributedLock(
            WavesDistributedLockProperties(retryMinDelayMs = 10L, retryMaxDelayMs = 15L),
        )
        val handle = lock.tryLock("doc:D1", Duration.ofSeconds(10))
        assertThat(handle).isNotNull()

        val start = System.currentTimeMillis()
        val result = lock.withLock("doc:D1", Duration.ofSeconds(10), waitTimeout = Duration.ofMillis(60)) {
            "should-not-run"
        }
        val elapsed = System.currentTimeMillis() - start

        assertThat(result).isEqualTo(LockExecutionResult.Skipped(LockSkipReason.ALREADY_LOCKED))
        assertThat(elapsed).isGreaterThanOrEqualTo(45L)
        handle!!.unlock()
    }

    @Test
    fun `empty keys return noop handle and blank keys are rejected`() {
        val lock = LocalDistributedLock()
        val noop = lock.tryLockAll(emptyList(), Duration.ofSeconds(5))
        assertThat(noop).isSameAs(NoOpLockHandle)
        val res = lock.withLocks(emptyList(), Duration.ofSeconds(5)) { 42 }
        assertThat(res).isEqualTo(LockExecutionResult.Executed(42))

        assertThatThrownBy { lock.tryLock("   ", Duration.ofSeconds(5)) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { lock.tryLock("bad key", Duration.ofSeconds(5)) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy {
            lock.tryLockAll((1..501).map { "k:$it" }, Duration.ofSeconds(5))
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `scheduled lock enforces cadence cooldown only for scheduled calls and not on failure`() {
        val clock = MutableClock(Instant.parse("2027-01-01T00:00:00Z"))
        val registry = SimpleMeterRegistry()
        val lock = LocalDistributedLock(meterRegistry = registry, clock = clock)

        // Failed scheduled run must NOT write cadence cooldown
        assertThatThrownBy {
            lock.withScheduledLock(
                key = "connector:sync:orders:medusa:SHOP1",
                ttl = Duration.ofSeconds(30),
                cadenceCooldown = Duration.ofSeconds(20),
            ) {
                throw IllegalStateException("transient boom")
            }
        }.isInstanceOf(IllegalStateException::class.java)

        // Immediate retry succeeds and starts cooldown
        val run1 = lock.withScheduledLock(
            key = "connector:sync:orders:medusa:SHOP1",
            ttl = Duration.ofSeconds(30),
            cadenceCooldown = Duration.ofSeconds(20),
        ) { "ok" }
        assertThat(run1).isEqualTo(LockExecutionResult.Executed("ok"))

        // Scheduled call inside cooldown is skipped
        val run2 = lock.withScheduledLock(
            key = "connector:sync:orders:medusa:SHOP1",
            ttl = Duration.ofSeconds(30),
            cadenceCooldown = Duration.ofSeconds(20),
        ) { "skipped" }
        assertThat(run2).isEqualTo(LockExecutionResult.Skipped(LockSkipReason.CADENCE_COOLDOWN))

        // Manual withLock ignores cooldown and runs immediately
        val manual = lock.withLock(
            key = "connector:sync:orders:medusa:SHOP1",
            ttl = Duration.ofSeconds(30),
        ) { "manual-ok" }
        assertThat(manual).isEqualTo(LockExecutionResult.Executed("manual-ok"))

        // After cooldown expires, scheduled call runs again
        clock.advance(Duration.ofSeconds(21))
        val run3 = lock.withScheduledLock(
            key = "connector:sync:orders:medusa:SHOP1",
            ttl = Duration.ofSeconds(30),
            cadenceCooldown = Duration.ofSeconds(20),
        ) { "ok-again" }
        assertThat(run3).isEqualTo(LockExecutionResult.Executed("ok-again"))

        assertThat(
            registry.counter(
                "waves_distributed_lock_attempts_total",
                "backend", "local",
                "lock", "connector:sync:orders",
                "outcome", "cooldown",
            ).count(),
        ).isEqualTo(1.0)
    }

    @Test
    fun `metricTag keeps cardinality low for dynamic resource ids`() {
        assertThat(DistributedLockKeys.metricTag(emptyList())).isEqualTo("empty")
        assertThat(DistributedLockKeys.metricTag(listOf("connector:sync:orders:medusa:SHOP1")))
            .isEqualTo("connector:sync:orders")
        assertThat(DistributedLockKeys.metricTag(listOf("trade:order:SO-1", "trade:order:SO-2")))
            .isEqualTo("trade:order:batch")
        assertThat(DistributedLockKeys.metricTag(listOf("a:1", "b:2")))
            .isEqualTo("batch")
    }
}
