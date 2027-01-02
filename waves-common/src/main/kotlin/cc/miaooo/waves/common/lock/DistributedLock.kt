package cc.miaooo.waves.common.lock

import java.time.Duration

/**
 * 分布式锁跳过执行的原因。
 */
enum class LockSkipReason {
    /** 互斥锁当前被其他实例/线程持有。 */
    ALREADY_LOCKED,

    /** 定时任务仍处于节拍冷却窗口内（手动触发不检查此状态）。 */
    CADENCE_COOLDOWN,

    /** 锁后端（如 Redis）发生异常且策略为 [LockFailPolicy.FAIL_CLOSED]。 */
    BACKEND_ERROR,
}

/**
 * 分布式锁执行结果。
 */
sealed interface LockExecutionResult<out T> {
    data class Executed<T>(val value: T) : LockExecutionResult<T>
    data class Skipped(val reason: LockSkipReason, val message: String? = null) : LockExecutionResult<Nothing>
}

/**
 * 可自动关闭的分布式锁句柄（支持单键与多键原子回滚释放）。
 */
interface LockHandle : AutoCloseable {
    val keys: List<String>
    val ownerToken: String
    fun unlock()
    override fun close() = unlock()
}

internal object NoOpLockHandle : LockHandle {
    override val keys: List<String> = emptyList()
    override val ownerToken: String = "noop"
    override fun unlock() = Unit
}

/**
 * 锁 Key 规范化与低基数指标标签工具。
 */
object DistributedLockKeys {

    private val WHITESPACE_REGEX = Regex("\\s")
    private const val MAX_STATIC_SEGMENTS_FOR_METRIC = 3

    fun normalizeKey(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "分布式锁 key 不能为空" }
        require(!WHITESPACE_REGEX.containsMatchIn(trimmed)) { "分布式锁 key 不能包含空白字符: '$raw'" }
        return trimmed
    }

    /**
     * 规范化并去重、按字典序升序排列，保证多键加锁顺序全局一致、杜绝交叉死锁。
     */
    fun normalizeKeys(keys: Collection<String>): List<String> {
        if (keys.isEmpty()) return emptyList()
        return keys.asSequence()
            .map(::normalizeKey)
            .distinct()
            .sorted()
            .toList()
    }

    fun forResource(namespace: String, resourceId: Any): String {
        val ns = normalizeKey(namespace).trimEnd(':')
        require(ns.isNotEmpty()) { "分布式锁 namespace 不能为空" }
        val id = normalizeKey(resourceId.toString())
        return "$ns:$id"
    }

    /**
     * 将多个 ID / 单据号映射为规范化、去重、字典序升序排列的锁 Key 列表（忽略空白元素）。
     */
    fun forResources(namespace: String, resourceIds: Collection<Any>): List<String> {
        if (resourceIds.isEmpty()) return emptyList()
        val ns = normalizeKey(namespace).trimEnd(':')
        require(ns.isNotEmpty()) { "分布式锁 namespace 不能为空" }
        return resourceIds.asSequence()
            .map { it.toString().trim() }
            .filter { it.isNotEmpty() }
            .map {
                require(!WHITESPACE_REGEX.containsMatchIn(it)) {
                    "分布式锁资源标识不能包含空白字符: '$it'"
                }
                "$ns:$it"
            }
            .distinct()
            .sorted()
            .toList()
    }

    /**
     * 构造低基数 Prometheus tag，防止动态订单号/单据号导致指标基数爆炸。
     */
    fun metricTag(keys: List<String>): String {
        if (keys.isEmpty()) return "empty"
        if (keys.size == 1) {
            val segments = keys[0].split(':')
            return segments.take(MAX_STATIC_SEGMENTS_FOR_METRIC).joinToString(":")
        }
        val splitKeys = keys.map { it.split(':') }
        val minLen = splitKeys.minOf { it.size }
        val common = mutableListOf<String>()
        for (i in 0 until minLen.coerceAtMost(MAX_STATIC_SEGMENTS_FOR_METRIC)) {
            val seg = splitKeys[0][i]
            if (splitKeys.all { it[i] == seg }) {
                common.add(seg)
            } else {
                break
            }
        }
        return if (common.isNotEmpty()) "${common.joinToString(":")}:batch" else "batch"
    }
}

/**
 * 轻量分布式锁统一抽象。
 *
 * - 支持单键互斥锁；
 * - 原生支持多 ID / 单据号批量锁（自动去重、字典序排序防死锁、部分失败原子回滚、可选抖动等待重试）；
 * - 支持定时任务专用双 Key 锁（运行期互斥 Key 与节拍冷却 Key 解耦，手动触发不被冷却阻塞）。
 */
interface DistributedLock {

    fun tryLock(
        key: String,
        ttl: Duration,
        maxHold: Duration = Duration.ZERO,
        waitTimeout: Duration = Duration.ZERO,
    ): LockHandle? = tryLockAll(listOf(key), ttl, maxHold, waitTimeout)

    fun tryLockAll(
        keys: Collection<String>,
        ttl: Duration,
        maxHold: Duration = Duration.ZERO,
        waitTimeout: Duration = Duration.ZERO,
    ): LockHandle?

    fun <T> withLock(
        key: String,
        ttl: Duration,
        maxHold: Duration = Duration.ZERO,
        waitTimeout: Duration = Duration.ZERO,
        action: () -> T,
    ): LockExecutionResult<T> = withLocks(listOf(key), ttl, maxHold, waitTimeout, action)

    fun <T> withLocks(
        keys: Collection<String>,
        ttl: Duration,
        maxHold: Duration = Duration.ZERO,
        waitTimeout: Duration = Duration.ZERO,
        action: () -> T,
    ): LockExecutionResult<T>

    fun <T> withResourceLocks(
        namespace: String,
        resourceIds: Collection<Any>,
        ttl: Duration,
        maxHold: Duration = Duration.ZERO,
        waitTimeout: Duration = Duration.ZERO,
        action: () -> T,
    ): LockExecutionResult<T> = withLocks(
        keys = DistributedLockKeys.forResources(namespace, resourceIds),
        ttl = ttl,
        maxHold = maxHold,
        waitTimeout = waitTimeout,
        action = action,
    )

    fun <T> withScheduledLock(
        key: String,
        ttl: Duration,
        cadenceCooldown: Duration = Duration.ZERO,
        maxHold: Duration = Duration.ZERO,
        action: () -> T,
    ): LockExecutionResult<T>
}

/**
 * 仅供自适应路由使用的后端封装接口（不继承 [DistributedLock]，确保容器中仅存在唯一的
 * [AdaptiveDistributedLock] Bean，且隔离 Redis 类型避免无 Redis 依赖的服务触发类加载错误）。
 */
interface RedisLockBackend {
    fun isAvailable(): Boolean
    fun asDistributedLock(): DistributedLock
}
