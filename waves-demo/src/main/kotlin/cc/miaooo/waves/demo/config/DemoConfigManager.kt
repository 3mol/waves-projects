package cc.miaooo.waves.demo.config

import cc.miaooo.waves.common.exception.BusinessException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

/**
 * 运行时演示参数管理器：维护 global、roles、预置场景与乐观锁版本号。
 */
@Component
class DemoConfigManager(
    props: DemoProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val version = AtomicLong(1L)

    @Volatile
    private var currentScenario: String = props.defaultScenario

    @Volatile
    private var globalConfig: GlobalConfig = GlobalConfig(timeScale = 1.0)

    private val baseRoles: List<RoleConfig> = listOf(
        RoleConfig(
            role = "order_reviewer",
            displayName = "审单员",
            actor = "demo_order_reviewer",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, p50Ms = 600L, p95Ms = 1500L),
            capacity = 1,
            pollIntervalMs = 2000L,
            batchSize = 10,
            cancelRate = 0.0,
        ),
        RoleConfig(
            role = "picker",
            displayName = "拣货员",
            actor = "demo_picker",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.LOGNORMAL, p50Ms = 1200L, p95Ms = 3000L),
            capacity = 2,
            pollIntervalMs = 2000L,
            batchSize = 10,
            cancelRate = 0.0,
        ),
        RoleConfig(
            role = "packer",
            displayName = "打包交接员",
            actor = "demo_packer",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, p50Ms = 900L, p95Ms = 2200L),
            capacity = 2,
            pollIntervalMs = 2000L,
            batchSize = 10,
        ),
        RoleConfig(
            role = "carrier",
            displayName = "承运商",
            actor = "demo_carrier",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.LOGNORMAL, p50Ms = 1000L, p95Ms = 2800L),
            capacity = 2,
            pollIntervalMs = 2500L,
            batchSize = 10,
            errorRate = 0.0,
        ),
    )

    private val roles = LinkedHashMap<String, RoleConfig>().apply {
        baseRoles.forEach { put(it.role, it) }
    }

    val scenarios: List<ScenarioPreset> = listOf(
        ScenarioPreset(
            name = "smoke",
            description = "低速冒烟，快速验证主链路连通",
            global = GlobalConfig(timeScale = 0.5),
            roleOverrides = mapOf(
                "order_reviewer" to RoleOverride(capacity = 1, pollIntervalMs = 1500L),
                "picker" to RoleOverride(capacity = 1, pollIntervalMs = 1500L),
                "packer" to RoleOverride(capacity = 1, pollIntervalMs = 1500L),
                "carrier" to RoleOverride(capacity = 1, pollIntervalMs = 1500L),
            ),
        ),
        ScenarioPreset(
            name = "steady",
            description = "稳态持续运行，平衡各角色吞吐",
            global = GlobalConfig(timeScale = 1.0),
            roleOverrides = emptyMap(),
        ),
        ScenarioPreset(
            name = "bottleneck-picker",
            description = "压低拣货员人手并拉高耗时，观测积压向下游传导",
            global = GlobalConfig(timeScale = 1.0),
            roleOverrides = mapOf(
                "picker" to RoleOverride(
                    capacity = 1,
                    pollIntervalMs = 4000L,
                    thinkTime = ThinkTimeConfig(ThinkTimeDistribution.LOGNORMAL, p50Ms = 6000L, p95Ms = 15000L),
                ),
            ),
        ),
    )

    init {
        if (scenarios.any { it.name == currentScenario }) {
            applyScenarioInternal(currentScenario)
        } else {
            currentScenario = "steady"
        }
    }

    @Synchronized
    fun snapshot(): DemoConfigSnapshot = DemoConfigSnapshot(
        version = version.get(),
        scenario = currentScenario,
        global = globalConfig,
        roles = roles.values.toList(),
    )

    fun roleConfig(role: String): RoleConfig =
        roles[role] ?: throw BusinessException(BusinessException.DEMO_ROLE_NOT_FOUND, "未找到演示角色: $role")

    fun globalConfig(): GlobalConfig = globalConfig

    fun currentScenario(): String = currentScenario

    fun listScenarios(): List<ScenarioSummary> = scenarios.map {
        ScenarioSummary(
            name = it.name,
            description = it.description,
            active = it.name == currentScenario,
        )
    }

    @Synchronized
    fun patchGlobal(request: GlobalConfigPatchRequest): DemoConfigSnapshot {
        checkVersion(request.version)
        val nextScale = request.timeScale ?: globalConfig.timeScale
        if (!nextScale.isFinite() || nextScale <= 0.0) {
            throw BusinessException(BusinessException.DEMO_INVALID_CONFIG, "timeScale 必须为大于 0 的有限数值")
        }
        val before = globalConfig
        globalConfig = GlobalConfig(timeScale = nextScale)
        val nextVer = version.incrementAndGet()
        log.info("CONTROL global updated version={} before={} after={}", nextVer, before, globalConfig)
        return snapshot()
    }

    @Synchronized
    fun patchRole(role: String, request: RoleConfigPatchRequest): DemoConfigSnapshot {
        checkVersion(request.version)
        val existing = roles[role]
            ?: throw BusinessException(BusinessException.DEMO_ROLE_NOT_FOUND, "未找到演示角色: $role")

        val next = existing.copy(
            enabled = request.enabled ?: existing.enabled,
            thinkTime = request.thinkTime ?: existing.thinkTime,
            capacity = request.capacity ?: existing.capacity,
            pollIntervalMs = request.pollIntervalMs ?: existing.pollIntervalMs,
            batchSize = request.batchSize ?: existing.batchSize,
            shift = request.shift ?: existing.shift,
            errorRate = request.errorRate ?: existing.errorRate,
            cancelRate = request.cancelRate ?: existing.cancelRate,
            claimEnabled = request.claimEnabled ?: existing.claimEnabled,
            extra = request.extra ?: existing.extra,
        )
        validateRole(next)
        roles[role] = next
        val nextVer = version.incrementAndGet()
        log.info("CONTROL role updated version={} role={} before={} after={}", nextVer, role, existing, next)
        return snapshot()
    }

    @Synchronized
    fun applyScenario(name: String): DemoConfigSnapshot {
        applyScenarioInternal(name)
        val nextVer = version.incrementAndGet()
        log.info("CONTROL scenario applied version={} scenario={}", nextVer, name)
        return snapshot()
    }

    private fun applyScenarioInternal(name: String) {
        val preset = scenarios.firstOrNull { it.name == name }
            ?: throw BusinessException(BusinessException.DEMO_SCENARIO_NOT_FOUND, "未找到演示场景: $name")
        globalConfig = preset.global
        baseRoles.forEach { base ->
            val ov = preset.roleOverrides[base.role]
            roles[base.role] = if (ov == null) {
                base
            } else {
                base.copy(
                    enabled = ov.enabled ?: base.enabled,
                    thinkTime = ov.thinkTime ?: base.thinkTime,
                    capacity = ov.capacity ?: base.capacity,
                    pollIntervalMs = ov.pollIntervalMs ?: base.pollIntervalMs,
                    errorRate = ov.errorRate ?: base.errorRate,
                    cancelRate = ov.cancelRate ?: base.cancelRate,
                    claimEnabled = ov.claimEnabled ?: base.claimEnabled,
                )
            }
        }
        currentScenario = preset.name
    }

    private fun checkVersion(expected: Long) {
        val actual = version.get()
        if (expected != actual) {
            throw BusinessException(
                BusinessException.CONCURRENT_CONFLICT,
                "配置版本冲突：期望 $expected，当前 $actual，请刷新后重试",
            )
        }
    }

    private fun validateRole(cfg: RoleConfig) {
        if (cfg.thinkTime.p50Ms < 0L) invalid("thinkTime.p50Ms 不能小于 0")
        if (cfg.thinkTime.p95Ms < cfg.thinkTime.p50Ms) invalid("thinkTime.p95Ms 不能小于 p50Ms")
        if (cfg.capacity < 0) invalid("capacity 不能小于 0")
        if (cfg.pollIntervalMs <= 0L) invalid("pollIntervalMs 必须大于 0")
        if (cfg.batchSize < 1) invalid("batchSize 必须大于等于 1")
        if (cfg.errorRate !in 0.0..1.0) invalid("errorRate 必须在 0~1 之间")
        if (cfg.cancelRate !in 0.0..1.0) invalid("cancelRate 必须在 0~1 之间")
        if (cfg.shift.startHour !in 0..23 || cfg.shift.endHour !in 0..23) {
            invalid("shift.startHour/endHour 必须在 0~23 之间")
        }
        runCatching { ZoneId.of(cfg.shift.timezone) }.onFailure {
            invalid("shift.timezone 非法: ${cfg.shift.timezone}")
        }
    }

    private fun invalid(message: String): Nothing =
        throw BusinessException(BusinessException.DEMO_INVALID_CONFIG, message)
}
