package cc.miaooo.waves.stats.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.stats.cache.StatsReadCache
import cc.miaooo.waves.stats.repository.StatsFactJournalRepository
import cc.miaooo.waves.stats.security.RequirePermission
import cc.miaooo.waves.stats.security.StatsPermission
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class StatsStatusResponse(
    val service: String,
    val journalCount: Long,
    val cacheEnabled: Boolean,
)

@RestController
@RequestMapping("/api/stats")
class StatsStatusController(
    private val factJournalRepository: StatsFactJournalRepository,
    private val readCache: StatsReadCache,
) {
    @GetMapping("/status")
    @RequirePermission(StatsPermission.DASHBOARD_READ)
    fun status(): ResponseDto<StatsStatusResponse> = ResponseDto.success(
        StatsStatusResponse(
            service = "waves-stats",
            journalCount = factJournalRepository.count(),
            cacheEnabled = readCache.enabled,
        ),
    )
}
