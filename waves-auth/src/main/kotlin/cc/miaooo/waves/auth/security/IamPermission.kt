package cc.miaooo.waves.auth.security

import cc.miaooo.waves.common.security.BasePermission
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.common.security.PermissionBinding

enum class IamPermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "iam",
    override val group: String,
) : BasePermission {
    USER_READ("iam:user:read", "查看用户", group = "用户管理"),
    USER_WRITE("iam:user:write", "管理用户", group = "用户管理"),
    SESSION_KICK("iam:session:kick", "管理在线会话与踢下线", group = "会话管控"),
    ROLE_READ("iam:role:read", "查看角色与权限", group = "角色权限"),
    ROLE_WRITE("iam:role:write", "管理角色与授权", group = "角色权限"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: IamPermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
