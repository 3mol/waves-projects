package cc.miaooo.waves.stats.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.stats.dto.StatsRebuildRequest
import cc.miaooo.waves.stats.projection.StatsRebuildResult
import cc.miaooo.waves.stats.projection.StatsRebuildService
import cc.miaooo.waves.stats.security.RequirePermission
import cc.miaooo.waves.stats.security.StatsPermission
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/stats/admin")
class StatsAdminController(
    private val statsRebuildService: StatsRebuildService,
) {

    @PostMapping("/rebuild")
    @RequirePermission(StatsPermission.ADMIN_WRITE)
    fun rebuild(
        @RequestBody(required = false) request: StatsRebuildRequest?,
    ): ResponseDto<StatsRebuildResult> =
        ResponseDto.success(statsRebuildService.rebuild(request?.fromDate, request?.toDate))
}
