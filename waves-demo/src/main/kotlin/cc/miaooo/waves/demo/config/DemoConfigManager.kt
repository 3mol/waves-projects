package cc.miaooo.waves.demo.config

import cc.miaooo.waves.common.exception.BusinessException
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml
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
        RoleConfig(
            role = "buyer",
            displayName = "采购员",
            actor = "demo_buyer",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, p50Ms = 1000L, p95Ms = 2500L),
            capacity = 1,
            pollIntervalMs = 5000L,
            batchSize = 10,
            extra = mapOf("reorderThreshold" to 200, "reorderQty" to 300),
        ),
        RoleConfig(
            role = "supplier",
            displayName = "供应商",
            actor = "demo_supplier",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.LOGNORMAL, p50Ms = 1500L, p95Ms = 4000L),
            capacity = 1,
            pollIntervalMs = 3000L,
            batchSize = 10,
        ),
        RoleConfig(
            role = "receiver",
            displayName = "收货员",
            actor = "demo_receiver",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, p50Ms = 800L, p95Ms = 2000L),
            capacity = 1,
            pollIntervalMs = 3000L,
            batchSize = 10,
            extra = mapOf("partialReceiveRate" to 0.0),
        ),
        RoleConfig(
            role = "transfer_planner",
            displayName = "调拨计划员",
            actor = "demo_transfer_planner",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, p50Ms = 1200L, p95Ms = 3000L),
            capacity = 1,
            pollIntervalMs = 8000L,
            batchSize = 5,
            extra = mapOf("transferThreshold" to 50, "transferQty" to 50),
        ),
        RoleConfig(
            role = "transfer_ops",
            displayName = "调拨仓干线",
            actor = "demo_transfer_ops",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.LOGNORMAL, p50Ms = 1200L, p95Ms = 3500L),
            capacity = 1,
            pollIntervalMs = 3000L,
            batchSize = 10,
        ),
        RoleConfig(
            role = "finance",
            displayName = "财务",
            actor = "demo_finance",
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, p50Ms = 1000L, p95Ms = 2500L),
            capacity = 1,
            pollIntervalMs = 6000L,
            batchSize = 10,
        ),
        RoleConfig(
            role = "task_user",
            displayName = "任务中心用户",
            actor = "demo_task_user",
            enabled = false,
            thinkTime = ThinkTimeConfig(ThinkTimeDistribution.FIXED, p50Ms = 1000L, p95Ms = 1000L),
            capacity = 1,
            pollIntervalMs = 30000L,
            batchSize = 1,
        ),
    )

    private val roles = LinkedHashMap<String, RoleConfig>().apply {
        baseRoles.forEach { put(it.role, it) }
    }

    private data class CustomScenarioSnapshot(
        val name: String,
        val description: String,
        val global: GlobalConfig,
        val roles: List<RoleConfig>,
    )

    private val customScenarios = LinkedHashMap<String, CustomScenarioSnapshot>()
    private val scenarioNameRegex = Regex("^[a-z0-9][a-z0-9_-]{1,47}$")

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
            name = "stress",
            description = "高并发压测吞吐与延迟（timeScale=0.3）",
            global = GlobalConfig(timeScale = 0.3),
            roleOverrides = mapOf(
                "order_reviewer" to RoleOverride(capacity = 3, pollIntervalMs = 800L),
                "picker" to RoleOverride(capacity = 4, pollIntervalMs = 800L),
                "packer" to RoleOverride(capacity = 4, pollIntervalMs = 800L),
                "carrier" to RoleOverride(capacity = 4, pollIntervalMs = 1000L),
                "buyer" to RoleOverride(capacity = 2, pollIntervalMs = 2000L),
                "supplier" to RoleOverride(capacity = 2, pollIntervalMs = 1500L),
                "receiver" to RoleOverride(capacity = 2, pollIntervalMs = 1500L),
            ),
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
        ScenarioPreset(
            name = "chaos",
            description = "注入取消/异常/部分收货，并关闭领取锁压测 9001 乐观锁",
            global = GlobalConfig(timeScale = 0.6),
            roleOverrides = mapOf(
                "order_reviewer" to RoleOverride(capacity = 2, cancelRate = 0.15, duplicateSubmitRate = 0.15, claimEnabled = false),
                "picker" to RoleOverride(capacity = 3, claimEnabled = false),
                "packer" to RoleOverride(capacity = 3, duplicateSubmitRate = 0.15, claimEnabled = false),
                "carrier" to RoleOverride(capacity = 2, errorRate = 0.15, claimEnabled = false),
                "receiver" to RoleOverride(capacity = 2, extra = mapOf("partialReceiveRate" to 0.5)),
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

    @Synchronized
    fun listScenarios(): List<ScenarioSummary> {
        val builtIn = scenarios.map {
            ScenarioSummary(
                name = it.name,
                description = it.description,
                active = it.name == currentScenario,
                builtIn = true,
            )
        }
        val custom = customScenarios.values.map {
            ScenarioSummary(
                name = it.name,
                description = it.description,
                active = it.name == currentScenario,
                builtIn = false,
            )
        }
        return builtIn + custom
    }

    @Synchronized
    fun saveCurrentAsScenario(request: SaveScenarioRequest): ScenarioSummary {
        val name = request.name.trim()
        validateCustomScenarioName(name)
        val snap = CustomScenarioSnapshot(
            name = name,
            description = request.description.trim().ifBlank { "自定义场景" },
            global = globalConfig,
            roles = roles.values.toList(),
        )
        customScenarios[name] = snap
        currentScenario = name
        val nextVer = version.incrementAndGet()
        log.info("CONTROL scenario saved version={} scenario={}", nextVer, name)
        return ScenarioSummary(name = snap.name, description = snap.description, active = true, builtIn = false)
    }

    @Synchronized
    fun deleteCustomScenario(name: String) {
        if (scenarios.any { it.name == name }) {
            throw BusinessException(BusinessException.DEMO_INVALID_CONFIG, "内置场景不可删除: $name")
        }
        if (customScenarios.remove(name) == null) {
            throw BusinessException(BusinessException.DEMO_SCENARIO_NOT_FOUND, "未找到自定义场景: $name")
        }
        if (currentScenario == name) {
            applyScenarioInternal("steady")
        }
        version.incrementAndGet()
        log.info("CONTROL scenario deleted scenario={}", name)
    }

    @Synchronized
    fun exportCurrentAsYaml(objectMapper: ObjectMapper): ExportScenarioYamlResponse {
        val data = linkedMapOf<String, Any>(
            "name" to currentScenario,
            "description" to (
                scenarios.firstOrNull { it.name == currentScenario }?.description
                    ?: customScenarios[currentScenario]?.description
                    ?: "导出场景"
                ),
            "global" to objectMapper.convertValue(globalConfig, object : TypeReference<Map<String, Any>>() {}),
            "roles" to roles.values.map { roleCfg ->
                objectMapper.convertValue(roleCfg, object : TypeReference<Map<String, Any>>() {})
            },
        )
        val options = DumperOptions().apply {
            defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
            isPrettyFlow = true
            indent = 2
        }
        val yaml = Yaml(options).dump(data)
        return ExportScenarioYamlResponse(
            scenario = currentScenario,
            fileName = "waves-demo-$currentScenario.yaml",
            yaml = yaml,
        )
    }

    @Synchronized
    fun importFromYaml(request: ImportScenarioYamlRequest, objectMapper: ObjectMapper): DemoConfigSnapshot {
        val parsed = runCatching { Yaml().load<Any>(request.yaml) }.getOrElse {
            invalid("YAML 解析失败: ${it.message}")
        }
        val root = parsed as? Map<*, *> ?: invalid("YAML 顶层必须是映射对象")
        val name = root["name"]?.toString()?.trim() ?: invalid("YAML 缺少 name 字段")
        validateCustomScenarioName(name)
        val description = root["description"]?.toString()?.trim().orEmpty().ifBlank { "导入场景" }

        val rawGlobal = root["global"] ?: invalid("YAML 缺少 global 字段")
        val importedGlobal = runCatching {
            objectMapper.convertValue(rawGlobal, GlobalConfig::class.java)
        }.getOrElse { invalid("global 配置非法: ${it.message}") }
        if (!importedGlobal.timeScale.isFinite() || importedGlobal.timeScale <= 0.0) {
            invalid("global.timeScale 必须为大于 0 的有限数值")
        }

        val rawRoles = root["roles"] as? List<*> ?: invalid("YAML 缺少 roles 列表")
        val mergedRoles = LinkedHashMap<String, RoleConfig>().apply {
            baseRoles.forEach { put(it.role, it) }
        }
        rawRoles.forEach { item ->
            val roleCfg = runCatching {
                objectMapper.convertValue(item, RoleConfig::class.java)
            }.getOrElse { invalid("role 配置非法: ${it.message}") }
            if (roleCfg.role !in mergedRoles) {
                invalid("未知演示角色: ${roleCfg.role}")
            }
            validateRole(roleCfg)
            mergedRoles[roleCfg.role] = roleCfg
        }

        customScenarios[name] = CustomScenarioSnapshot(
            name = name,
            description = description,
            global = importedGlobal,
            roles = mergedRoles.values.toList(),
        )
        if (request.applyImmediately) {
            globalConfig = importedGlobal
            roles.clear()
            mergedRoles.forEach { (k, v) -> roles[k] = v }
            currentScenario = name
        }
        val nextVer = version.incrementAndGet()
        log.info("CONTROL scenario imported version={} scenario={} apply={}", nextVer, name, request.applyImmediately)
        return snapshot()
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
            duplicateSubmitRate = request.duplicateSubmitRate ?: existing.duplicateSubmitRate,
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
        val custom = customScenarios[name]
        if (custom != null) {
            globalConfig = custom.global
            roles.clear()
            custom.roles.forEach { roles[it.role] = it }
            currentScenario = custom.name
            return
        }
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
                    duplicateSubmitRate = ov.duplicateSubmitRate ?: base.duplicateSubmitRate,
                    claimEnabled = ov.claimEnabled ?: base.claimEnabled,
                    extra = ov.extra ?: base.extra,
                )
            }
        }
        currentScenario = preset.name
    }

    private fun validateCustomScenarioName(name: String) {
        if (!scenarioNameRegex.matches(name)) {
            invalid("场景名只允许小写字母/数字/-/_，长度 2~48 位，且须以字母或数字开头")
        }
        if (scenarios.any { it.name == name }) {
            invalid("不能覆盖内置场景: $name")
        }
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
        if (cfg.duplicateSubmitRate !in 0.0..1.0) invalid("duplicateSubmitRate 必须在 0~1 之间")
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
