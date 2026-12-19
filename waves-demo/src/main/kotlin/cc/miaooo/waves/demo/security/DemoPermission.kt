package cc.miaooo.waves.demo.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class DemoPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "demo",
    override val group: String = "演示控制台",
) : BasePermission {
    DEMO_VIEW("demo:view", "查看演示模式状态与日志"),
    DEMO_OPERATE("demo:operate", "启停与调整演示模式参数"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: DemoPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
