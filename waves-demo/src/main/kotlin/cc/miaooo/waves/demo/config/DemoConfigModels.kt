package cc.miaooo.waves.demo.config

enum class ThinkTimeDistribution {
    FIXED,
    UNIFORM,
    LOGNORMAL,
}

data class ThinkTimeConfig(
    val distribution: ThinkTimeDistribution = ThinkTimeDistribution.LOGNORMAL,
    val p50Ms: Long = 800L,
    val p95Ms: Long = 2000L,
)

data class ShiftConfig(
    val enabled: Boolean = false,
    val startHour: Int = 9,
    val endHour: Int = 18,
    val timezone: String = "Asia/Shanghai",
)

data class GlobalConfig(
    val timeScale: Double = 1.0,
)

data class RoleConfig(
    val role: String,
    val displayName: String,
    val actor: String,
    val enabled: Boolean = true,
    val thinkTime: ThinkTimeConfig = ThinkTimeConfig(),
    val capacity: Int = 1,
    val pollIntervalMs: Long = 2000L,
    val batchSize: Int = 10,
    val shift: ShiftConfig = ShiftConfig(),
    val errorRate: Double = 0.0,
    val cancelRate: Double = 0.0,
    val duplicateSubmitRate: Double = 0.0,
    val claimEnabled: Boolean = true,
    val extra: Map<String, Any> = emptyMap(),
)

data class DemoConfigSnapshot(
    val version: Long,
    val scenario: String,
    val global: GlobalConfig,
    val roles: List<RoleConfig>,
)

data class GlobalConfigPatchRequest(
    val version: Long,
    val timeScale: Double? = null,
)

data class RoleConfigPatchRequest(
    val version: Long,
    val enabled: Boolean? = null,
    val thinkTime: ThinkTimeConfig? = null,
    val capacity: Int? = null,
    val pollIntervalMs: Long? = null,
    val batchSize: Int? = null,
    val shift: ShiftConfig? = null,
    val errorRate: Double? = null,
    val cancelRate: Double? = null,
    val duplicateSubmitRate: Double? = null,
    val claimEnabled: Boolean? = null,
    val extra: Map<String, Any>? = null,
)

data class ScenarioSummary(
    val name: String,
    val description: String,
    val active: Boolean,
    val builtIn: Boolean = true,
)

data class SaveScenarioRequest(
    val name: String,
    val description: String = "",
)

data class ImportScenarioYamlRequest(
    val yaml: String,
    val applyImmediately: Boolean = true,
)

data class ExportScenarioYamlResponse(
    val scenario: String,
    val fileName: String,
    val yaml: String,
)

data class ScenarioPreset(
    val name: String,
    val description: String,
    val global: GlobalConfig,
    val roleOverrides: Map<String, RoleOverride>,
)

data class RoleOverride(
    val enabled: Boolean? = null,
    val thinkTime: ThinkTimeConfig? = null,
    val capacity: Int? = null,
    val pollIntervalMs: Long? = null,
    val errorRate: Double? = null,
    val cancelRate: Double? = null,
    val duplicateSubmitRate: Double? = null,
    val claimEnabled: Boolean? = null,
    val extra: Map<String, Any>? = null,
)
