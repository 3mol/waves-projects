package cc.miaooo.waves.ordersync.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class OrderSyncPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "order",
    override val group: String,
) : BasePermission {
    SYNC_READ("order:sync:read", "查看平台同步状态", group = "平台同步"),
    SYNC_TRIGGER("order:sync:trigger", "手动触发平台拉单", group = "平台同步"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: OrderSyncPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
