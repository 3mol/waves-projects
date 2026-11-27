package cc.miaooo.waves.task.security

import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAccessDeniedException
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.common.security.WavesAuthTokenCodec

enum class TaskPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "task",
    override val group: String,
) : BasePermission {
    JOB_READ("task:job:read", "查看任务与下载产物", group = "任务中心"),
    JOB_CANCEL("task:job:cancel", "取消任务", group = "任务中心"),
    IMPORT_CREATE("task:import:create", "发起导入与查看模板", group = "通用导入"),
    EXPORT_CREATE("task:export:create", "发起导出任务", group = "通用导出"),
    BACKGROUND_CREATE("task:background:create", "发起后台任务", group = "后台任务"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: TaskPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)

internal fun signTaskInternalToken(authProperties: WavesAuthProperties?): String? {
    val props = authProperties ?: return null
    val principal = AuthPrincipal(
        type = PrincipalType.INTERNAL_SERVICE,
        serviceName = "waves-task",
        actAsUser = AuthContextHolder.currentUserCode(),
    )
    return WavesAuthTokenCodec.sign(principal, props.internalSecret, props.contextTtlSeconds)
}

internal fun enforceTemplatePermission(authProperties: WavesAuthProperties, requiredPermission: String?) {
    if (!authProperties.enforce || requiredPermission.isNullOrBlank()) return
    val allowed = AuthContextHolder.get()?.hasPermission(requiredPermission) == true
    if (!allowed) {
        throw WavesAccessDeniedException("无权执行此模板操作: 需要权限 [$requiredPermission]")
    }
}

internal fun enforceAnyTemplatePermission(
    authProperties: WavesAuthProperties,
    requiredPermissions: Collection<String>,
) {
    if (!authProperties.enforce) return
    val perms = requiredPermissions.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (perms.isEmpty()) return
    val principal = AuthContextHolder.get()
    if (principal != null && perms.any { principal.hasPermission(it) }) return
    throw WavesAccessDeniedException("无权执行此模板操作: 需要任一权限 $perms")
}
