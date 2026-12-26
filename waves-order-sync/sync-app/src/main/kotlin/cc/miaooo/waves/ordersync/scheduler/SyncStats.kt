package cc.miaooo.waves.ordersync.scheduler

import cc.miaooo.waves.common.enum.SalesPlatform
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * 各 [OrderSynchronizer] 最近一轮的统计，供 admin endpoint 暴露。
 *
 * 设计为「最近一次快照」而非累计计数——便于一眼看出某平台是否正在产出。
 * 并发由 [ConcurrentHashMap] 保证，[record] 与 [snapshot] 不需要额外锁。
 */
@Component
class SyncStats {

    private val stats = ConcurrentHashMap<SalesPlatform, Snapshot>()

    /**
     * 记录某平台本轮统计。同 platform 后写覆盖前写。
     */
    fun record(
        platform: SalesPlatform,
        pulled: Int,
        published: Int,
        failed: Int,
        elapsedMs: Long,
        at: Instant = Instant.now(),
    ) {
        stats[platform] = Snapshot(
            lastTickAt = at,
            pulled = pulled,
            published = published,
            failed = failed,
            elapsedMs = elapsedMs,
        )
    }

    /** 返回当前所有平台的快照副本——调用方修改不影响内部状态。 */
    fun snapshot(): Map<SalesPlatform, Snapshot> = stats.toMap()

    /**
     * @property lastTickAt 最近一轮触发时间。
     * @property pulled 本轮拉取的订单数。
     * @property published 本轮成功投递到 Kafka 的订单数。
     * @property failed 本轮投递失败的订单数（`pulled - published`）。
     * @property elapsedMs 本轮总耗时（含拉取 + 投递）。
     */
    data class Snapshot(
        val lastTickAt: Instant,
        val pulled: Int,
        val published: Int,
        val failed: Int,
        val elapsedMs: Long,
    )
}
