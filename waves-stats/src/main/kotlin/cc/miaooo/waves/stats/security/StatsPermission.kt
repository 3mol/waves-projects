package cc.miaooo.waves.stats.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class StatsPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "stats",
    override val group: String,
) : BasePermission {
    DASHBOARD_READ("stats:dashboard:read", "查看经营看板", group = "经营统计"),
    ADMIN_WRITE("stats:admin:write", "重放重建统计宽表", group = "经营统计"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: StatsPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
