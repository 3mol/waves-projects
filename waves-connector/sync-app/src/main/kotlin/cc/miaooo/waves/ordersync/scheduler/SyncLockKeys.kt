package cc.miaooo.waves.ordersync.scheduler

import cc.miaooo.waves.common.enum.SalesPlatform
import java.time.Duration

/**
 * `waves-connector` 定时任务与手动触发共用的分布式锁 Key 规范与节拍冷却计算。
 */
object SyncLockKeys {

    fun legacyOrderSync(platform: SalesPlatform): String =
        "connector:sync:legacy:${platform.name}"

    fun orderPull(adapterName: String, shopCode: String): String =
        "connector:sync:orders:${normalizeSegment(adapterName)}:${normalizeSegment(shopCode)}"

    fun productPull(adapterName: String, shopCode: String): String =
        "connector:sync:products:${normalizeSegment(adapterName)}:${normalizeSegment(shopCode)}"

    /**
     * 计算定时任务节拍冷却窗口，确保多副本下维持 ~1x 配置频率；
     * 周期过短（< 1s）或倍率 <= 0 时关闭冷却，仅依赖运行期互斥锁。
     */
    fun computeCadenceCooldown(intervalMs: Long, cadenceRatio: Double): Duration {
        if (cadenceRatio <= 0.0 || intervalMs < 1000L) return Duration.ZERO
        val rawMs = (intervalMs * cadenceRatio).toLong()
        val cappedMs = rawMs.coerceAtMost(intervalMs - 500L).coerceAtLeast(0L)
        return Duration.ofMillis(cappedMs)
    }

    private fun normalizeSegment(raw: String): String {
        val cleaned = raw.trim().replace(Regex("\\s+"), "_")
        return if (cleaned.isEmpty()) "DEFAULT" else cleaned.uppercase()
    }
}
