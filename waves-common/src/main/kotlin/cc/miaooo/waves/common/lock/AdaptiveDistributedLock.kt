package cc.miaooo.waves.common.lock

import java.time.Duration

/**
 * 自适应分布式锁路由器：
 *
 * - 遵守 GraalVM Native Image 约束：不使用 `@ConditionalOnProperty` 在 AOT 期固化条件；
 * - 运行期根据 [WavesDistributedLockProperties.enabled] 与 Redis 后端可用性动态路由到 Redis 或进程内本地锁。
 */
class AdaptiveDistributedLock(
    private val properties: WavesDistributedLockProperties,
    private val localLock: DistributedLock,
    private val redisLock: RedisLockBackend? = null,
) : DistributedLock {

    internal fun activeDelegate(): DistributedLock =
        if (properties.enabled && redisLock?.isAvailable() == true) {
            redisLock.asDistributedLock()
        } else {
            localLock
        }

    override fun tryLockAll(
        keys: Collection<String>,
        ttl: Duration,
        maxHold: Duration,
        waitTimeout: Duration,
    ): LockHandle? = activeDelegate().tryLockAll(keys, ttl, maxHold, waitTimeout)

    override fun <T> withLocks(
        keys: Collection<String>,
        ttl: Duration,
        maxHold: Duration,
        waitTimeout: Duration,
        action: () -> T,
    ): LockExecutionResult<T> = activeDelegate().withLocks(keys, ttl, maxHold, waitTimeout, action)

    override fun <T> withScheduledLock(
        key: String,
        ttl: Duration,
        cadenceCooldown: Duration,
        maxHold: Duration,
        action: () -> T,
    ): LockExecutionResult<T> = activeDelegate().withScheduledLock(key, ttl, cadenceCooldown, maxHold, action)
}
