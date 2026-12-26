package cc.miaooo.waves.ordersync.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.impl.mock.MockSyncConfigDto
import cc.miaooo.waves.ordersync.impl.mock.MockSyncPatchRequest
import cc.miaooo.waves.ordersync.impl.mock.MockSyncState
import cc.miaooo.waves.ordersync.scheduler.SyncStats
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.security.RequirePermission
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class MockSyncStatusResponse(
    val available: Boolean,
    val running: Boolean,
    val config: MockSyncConfigDto,
    val stats: SyncStats.Snapshot?,
)

/**
 * Mock 同步器运行时控制接口，挂在网关 `/api/sync/mock` 下。
 */
@RestController
@RequestMapping("/api/sync/mock")
class MockSyncAdminController(
    private val mockSyncState: MockSyncState,
    private val stats: SyncStats,
) {

    @RequirePermission(OrderSyncPermission.SYNC_READ)
    @GetMapping
    fun status(): ResponseDto<MockSyncStatusResponse> = ResponseDto.success(buildResponse())

    @RequirePermission(OrderSyncPermission.SYNC_TRIGGER)
    @PostMapping("/start")
    fun start(): ResponseDto<MockSyncStatusResponse> {
        mockSyncState.start()
        return ResponseDto.success(buildResponse())
    }

    @RequirePermission(OrderSyncPermission.SYNC_TRIGGER)
    @PostMapping("/pause")
    fun pause(): ResponseDto<MockSyncStatusResponse> {
        mockSyncState.pause()
        return ResponseDto.success(buildResponse())
    }

    @RequirePermission(OrderSyncPermission.SYNC_TRIGGER)
    @PatchMapping
    fun update(@RequestBody patch: MockSyncPatchRequest): ResponseDto<MockSyncStatusResponse> {
        mockSyncState.update(patch)
        return ResponseDto.success(buildResponse())
    }

    private fun buildResponse(): MockSyncStatusResponse = MockSyncStatusResponse(
        available = mockSyncState.isAvailable(),
        running = mockSyncState.isRunning(),
        config = mockSyncState.snapshot(),
        stats = stats.snapshot()[SalesPlatform.INDEPENDENT],
    )
}
