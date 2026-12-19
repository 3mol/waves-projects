package cc.miaooo.waves.demo.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.PublicEndpoint
import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoConfigManager
import cc.miaooo.waves.demo.config.DemoConfigSnapshot
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.GlobalConfigPatchRequest
import cc.miaooo.waves.demo.config.RoleConfigPatchRequest
import cc.miaooo.waves.demo.config.ScenarioSummary
import cc.miaooo.waves.demo.engine.DemoRunState
import cc.miaooo.waves.demo.engine.RoleEngine
import cc.miaooo.waves.demo.engine.RoleRuntimeStats
import cc.miaooo.waves.demo.logging.ActionLogEntry
import cc.miaooo.waves.demo.logging.ActionRingBuffer
import cc.miaooo.waves.demo.security.DemoPermission
import cc.miaooo.waves.demo.security.RequirePermission
import com.fasterxml.jackson.databind.JsonNode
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

    private fun buildStatus(): DemoStatusResponse = DemoStatusResponse(
        state = roleEngine.state(),
        runId = roleEngine.runId,
        scenario = configManager.currentScenario(),
        uptimeSeconds = roleEngine.uptimeSeconds(),
    )
}
