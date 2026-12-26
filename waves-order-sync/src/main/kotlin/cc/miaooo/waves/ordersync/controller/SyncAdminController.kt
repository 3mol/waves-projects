package cc.miaooo.waves.ordersync.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.OrderSynchronizer
import cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher
import cc.miaooo.waves.ordersync.scheduler.SyncStats
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.security.RequirePermission
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 同步服务管理端点（开发/运维调试用）。挂在 gateway 的 `/api/sync` 路由下。
 *
 * - `GET /api/sync/status`——查看各平台最近一轮拉取统计。
 * - `POST /api/sync/trigger/{platform}`——手动触发某平台一轮拉取，不等待调度器。
 */
@RestController
@RequestMapping("/api/sync")
class SyncAdminController(
    private val synchronizers: List<OrderSynchronizer>,
    private val publisher: PlatformOrderPublisher,
    private val stats: SyncStats,
) {

    /** 各平台最近一轮的统计快照。 */
    @RequirePermission(OrderSyncPermission.SYNC_READ)
    @GetMapping("/status")
    fun status(): ResponseDto<Map<SalesPlatform, SyncStats.Snapshot>> =
        ResponseDto.success(stats.snapshot())

    /**
     * 手动触发某个平台一轮拉取并投递。返回成功投递条数。
     * 平台未注册（无对应 synchronizer bean）时返回 0，不抛异常。
     *
     * @param platform 路径变量，对应 [SalesPlatform] 枚举名。
     */
    @RequirePermission(OrderSyncPermission.SYNC_TRIGGER)
    @PostMapping("/trigger/{platform}")
    fun trigger(@PathVariable platform: SalesPlatform): ResponseDto<Int> {
        val matching = synchronizers.filter { it.platform == platform }
        if (matching.isEmpty()) return ResponseDto.success(0)
        var totalPublished = 0
        for (sync in matching) {
            val pulled = sync.pull()
            val published = publisher.publishAll(pulled)
            if (pulled.isNotEmpty() && published == pulled.size) {
                sync.onBatchPublished(pulled)
            }
            totalPublished += published
        }
        return ResponseDto.success(totalPublished)
    }
}
