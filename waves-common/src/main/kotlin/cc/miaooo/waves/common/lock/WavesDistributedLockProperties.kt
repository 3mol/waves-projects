package cc.miaooo.waves.common.lock

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 分布式锁后端（Redis）异常时的降级策略。
 */
enum class LockFailPolicy {
    /** 故障关闭（默认）：跳过本次执行并记录告警/指标，防止抖动期多副本并发冲突。 */
    FAIL_CLOSED,

    /** 故障放行：记录告警/指标后直接放行执行业务逻辑。 */
    FAIL_OPEN,
}

/**
 * `waves.lock.*` 通用分布式锁配置项。
 *
 * 默认关闭（`enabled = false`），保证 `in-memory` 与未接入 Redis 的服务零依赖降级为进程内锁；
 * `db` profile 且接入 Redis 的服务显式开启 `waves.lock.enabled=true`。
 */
@ConfigurationProperties(prefix = "waves.lock")
data class WavesDistributedLockProperties(
    var enabled: Boolean = false,
    var keyPrefix: String = "waves:lock",
    var defaultTtlMs: Long = 60_000L,
    var defaultMaxHoldMs: Long = 600_000L,
    var renewEnabled: Boolean = true,
    var renewPoolSize: Int = 1,
    var retryMinDelayMs: Long = 20L,
    var retryMaxDelayMs: Long = 50L,
    var maxBatchKeys: Int = 500,
    var failPolicy: LockFailPolicy = LockFailPolicy.FAIL_CLOSED,
)
