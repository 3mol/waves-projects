package cc.miaooo.waves.demo.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.PublicEndpoint
import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoConfigManager
import cc.miaooo.waves.demo.config.DemoConfigSnapshot
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.ExportScenarioYamlResponse
import cc.miaooo.waves.demo.config.GlobalConfigPatchRequest
import cc.miaooo.waves.demo.config.ImportScenarioYamlRequest
import cc.miaooo.waves.demo.config.RoleConfigPatchRequest
import cc.miaooo.waves.demo.config.SaveScenarioRequest
import cc.miaooo.waves.demo.config.ScenarioSummary
import cc.miaooo.waves.demo.engine.DemoRunState
import cc.miaooo.waves.demo.engine.RoleEngine
import cc.miaooo.waves.demo.engine.RoleRuntimeStats
import cc.miaooo.waves.demo.logging.ActionLogEntry
import cc.miaooo.waves.demo.logging.ActionResult
import cc.miaooo.waves.demo.logging.ActionRingBuffer
import cc.miaooo.waves.demo.security.DemoPermission
import cc.miaooo.waves.demo.security.RequirePermission
import cc.miaooo.waves.demo.tracker.DocumentTimeline
import cc.miaooo.waves.demo.tracker.DocumentTracker
import cc.miaooo.waves.demo.tracker.InvariantChecker
import cc.miaooo.waves.demo.tracker.InvariantViolation
import cc.miaooo.waves.demo.tracker.StuckDocumentDto
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.web.bind.annotation.DeleteMapping
import java.time.Instant
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class DemoStatusResponse(
    val state: DemoRunState,
    val runId: String,
    val scenario: String,
    val uptimeSeconds: Long,
    val resetCommand: String = "./scripts/demo-reset.sh",
)

data class ErrorSummaryItem(
    val role: String,
    val errorCode: Int?,
    val errorMsg: String? = null,
    val count: Long,
)

data class DemoReportResponse(
    val runId: String,
    val scenario: String,
    val generatedAt: String,
    val stuckDocuments: List<StuckDocumentDto>,
    val invariantViolations: List<InvariantViolation>,
    val dltOpenCount: Long,
    val outboxDeadCount: Long,
    val errorSummary: List<ErrorSummaryItem>,
)

data class RunSummaryResponse(
    val runId: String,
    val scenario: String,
    val uptimeSeconds: Long,
    val totalActions: Long,
    val totalFailed: Long,
    val roles: List<RoleRuntimeStats>,
)

/**
 * 演示模式控制与观测接口，挂在网关 /api/demo 路由下。
 */
@RestController
@RequestMapping("/api/demo")
class DemoControlController(
    private val props: DemoProperties,
    private val configManager: DemoConfigManager,
    private val roleEngine: RoleEngine,
    private val ringBuffer: ActionRingBuffer,
    private val http: RoleHttpClient,
    private val documentTracker: DocumentTracker,
    private val invariantChecker: InvariantChecker,
    private val objectMapper: ObjectMapper,
) {

    @PublicEndpoint
    @GetMapping("/status")
    fun status(): ResponseDto<DemoStatusResponse> = ResponseDto.success(buildStatus())

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/config")
    fun config(): ResponseDto<DemoConfigSnapshot> = ResponseDto.success(configManager.snapshot())

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PatchMapping("/global")
    fun patchGlobal(@RequestBody request: GlobalConfigPatchRequest): ResponseDto<DemoConfigSnapshot> =
        ResponseDto.success(configManager.patchGlobal(request))

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PatchMapping("/roles/{role}")
    fun patchRole(
        @PathVariable role: String,
        @RequestBody request: RoleConfigPatchRequest,
    ): ResponseDto<DemoConfigSnapshot> = ResponseDto.success(configManager.patchRole(role, request))

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/mock-sync")
    fun getMockSync(): ResponseDto<JsonNode> =
        ResponseDto.success(http.getJson("control", props.adminUsername, roleEngine.runId, "/api/sync/mock"))

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PatchMapping("/mock-sync")
    fun patchMockSync(@RequestBody body: Map<String, Any?>): ResponseDto<JsonNode> =
        ResponseDto.success(http.patchJson("control", props.adminUsername, roleEngine.runId, "/api/sync/mock", body))

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PostMapping("/start")
    fun start(): ResponseDto<DemoStatusResponse> {
        roleEngine.start()
        return ResponseDto.success(buildStatus())
    }

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PostMapping("/pause")
    fun pause(): ResponseDto<DemoStatusResponse> {
        roleEngine.pause()
        return ResponseDto.success(buildStatus())
    }

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/roles")
    fun roles(): ResponseDto<List<RoleRuntimeStats>> = ResponseDto.success(roleEngine.roleStats())

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/roles/{role}/actions")
    fun roleActions(
        @PathVariable role: String,
        @RequestParam(defaultValue = "50") limit: Int,
    ): ResponseDto<List<ActionLogEntry>> = ResponseDto.success(ringBuffer.listByRole(role, limit))

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/scenarios")
    fun scenarios(): ResponseDto<List<ScenarioSummary>> = ResponseDto.success(configManager.listScenarios())

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PostMapping("/scenarios/{name}/apply")
    fun applyScenario(@PathVariable name: String): ResponseDto<DemoConfigSnapshot> =
        ResponseDto.success(configManager.applyScenario(name))

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PostMapping("/scenarios")
    fun saveScenario(@RequestBody request: SaveScenarioRequest): ResponseDto<ScenarioSummary> =
        ResponseDto.success(configManager.saveCurrentAsScenario(request))

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @DeleteMapping("/scenarios/{name}")
    fun deleteScenario(@PathVariable name: String): ResponseDto<Unit> {
        configManager.deleteCustomScenario(name)
        return ResponseDto.success()
    }

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/scenarios/export")
    fun exportScenario(): ResponseDto<ExportScenarioYamlResponse> =
        ResponseDto.success(configManager.exportCurrentAsYaml(objectMapper))

    @RequirePermission(DemoPermission.DEMO_OPERATE)
    @PostMapping("/scenarios/import")
    fun importScenario(@RequestBody request: ImportScenarioYamlRequest): ResponseDto<DemoConfigSnapshot> =
        ResponseDto.success(configManager.importFromYaml(request, objectMapper))

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/docs/{code}/timeline")
    fun docTimeline(@PathVariable code: String): ResponseDto<DocumentTimeline?> =
        ResponseDto.success(documentTracker.getTimeline(code))

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/report")
    fun report(): ResponseDto<DemoReportResponse> {
        val stuck = documentTracker.detectStuck()
        val violations = invariantChecker.listViolations(50)
        val ops = invariantChecker.latestOpsHealth
        val errors = ringBuffer.recent(500)
            .filter { it.result != ActionResult.SUCCESS && it.result != ActionResult.SKIPPED }
            .groupBy { it.role to it.errorCode }
            .map { (k, items) ->
                ErrorSummaryItem(
                    role = k.first,
                    errorCode = k.second,
                    errorMsg = items.firstOrNull { !it.errorMsg.isNullOrBlank() }?.errorMsg,
                    count = items.size.toLong(),
                )
            }
            .sortedByDescending { it.count }
        return ResponseDto.success(
            DemoReportResponse(
                runId = roleEngine.runId,
                scenario = configManager.currentScenario(),
                generatedAt = Instant.now().toString(),
                stuckDocuments = stuck,
                invariantViolations = violations,
                dltOpenCount = ops.dltOpenCount,
                outboxDeadCount = ops.outboxDeadCount,
                errorSummary = errors,
            ),
        )
    }

    @RequirePermission(DemoPermission.DEMO_VIEW)
    @GetMapping("/runs/{runId}/summary")
    fun runSummary(@PathVariable runId: String): ResponseDto<RunSummaryResponse> {
        val roleStats = roleEngine.roleStats()
        val totalActions = roleStats.sumOf { it.completed + it.failed }
        val totalFailed = roleStats.sumOf { it.failed }
        return ResponseDto.success(
            RunSummaryResponse(
                runId = runId,
                scenario = configManager.currentScenario(),
                uptimeSeconds = roleEngine.uptimeSeconds(),
                totalActions = totalActions,
                totalFailed = totalFailed,
                roles = roleStats,
            ),
        )
    }

    private fun buildStatus(): DemoStatusResponse = DemoStatusResponse(
        state = roleEngine.state(),
        runId = roleEngine.runId,
        scenario = configManager.currentScenario(),
        uptimeSeconds = roleEngine.uptimeSeconds(),
    )
}
