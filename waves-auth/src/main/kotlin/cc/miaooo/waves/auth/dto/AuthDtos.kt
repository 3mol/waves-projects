package cc.miaooo.waves.auth.dto

import cc.miaooo.waves.auth.enum.PermissionStatus
import cc.miaooo.waves.auth.enum.RoleStatus
import cc.miaooo.waves.auth.enum.UserStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.LocalDateTime

data class LoginRequest(
    @field:NotBlank(message = "用户名不能为空")
    val username: String,
    @field:NotBlank(message = "密码不能为空")
    val password: String,
)

data class AuthUserDto(
    val userCode: String,
    val username: String,
    val displayName: String,
    val roles: List<String>,
    val permissions: List<String>,
)

data class LoginResponse(
    val token: String,
    val expiresIn: Long,
    val user: AuthUserDto,
)

data class ChangePasswordRequest(
    @field:NotBlank(message = "原密码不能为空")
    val oldPassword: String,
    @field:NotBlank(message = "新密码不能为空")
    @field:Size(min = 6, max = 128, message = "新密码长度需在 6 到 128 位之间")
    val newPassword: String,
)

data class IntrospectRequest(
    val token: String,
)

data class IntrospectResponse(
    val valid: Boolean,
    val userCode: String? = null,
    val username: String? = null,
    val displayName: String? = null,
    val roles: Set<String> = emptySet(),
    val permissions: Set<String> = emptySet(),
    val sessionId: String? = null,
    val exp: Long = 0L,
)

data class UserAuthzResponse(
    val userCode: String,
    val status: UserStatus,
    val roles: Set<String>,
    val permissions: Set<String>,
)

data class UserSummaryDto(
    val userCode: String,
    val username: String,
    val displayName: String,
    val status: UserStatus,
    val roleCodes: List<String>,
    val loginLocked: Boolean,
    val lastLoginAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)

data class CreateUserRequest(
    @field:NotBlank(message = "用户名不能为空")
    @field:Size(min = 2, max = 64, message = "用户名长度需在 2 到 64 位之间")
    val username: String,
    @field:NotBlank(message = "显示名称不能为空")
    @field:Size(max = 128, message = "显示名称不能超过 128 个字符")
    val displayName: String,
    @field:NotBlank(message = "初始密码不能为空")
    @field:Size(min = 6, max = 128, message = "密码长度需在 6 到 128 位之间")
    val password: String,
    val roleCodes: List<String> = emptyList(),
)

data class UpdateUserRequest(
    @field:NotBlank(message = "显示名称不能为空")
    @field:Size(max = 128, message = "显示名称不能超过 128 个字符")
    val displayName: String,
)

data class UpdateUserStatusRequest(
    val status: UserStatus,
)

data class ResetPasswordRequest(
    @field:NotBlank(message = "新密码不能为空")
    @field:Size(min = 6, max = 128, message = "新密码长度需在 6 到 128 位之间")
    val newPassword: String,
)

data class UpdateUserRolesRequest(
    val roleCodes: List<String>,
)

data class SessionInfoDto(
    val sessionId: String,
    val loginAt: Long,
    val lastActiveAt: Long,
    val maxExpireAt: Long,
    val ip: String?,
    val userAgent: String?,
    val current: Boolean,
)

data class RoleDto(
    val roleCode: String,
    val roleName: String,
    val description: String?,
    val builtIn: Boolean,
    val status: RoleStatus,
    val permissionCodes: List<String>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class CreateRoleRequest(
    @field:NotBlank(message = "角色编码不能为空")
    @field:Size(min = 2, max = 64, message = "角色编码长度需在 2 到 64 位之间")
    val roleCode: String,
    @field:NotBlank(message = "角色名称不能为空")
    @field:Size(max = 128, message = "角色名称不能超过 128 个字符")
    val roleName: String,
    val description: String? = null,
    val permissionCodes: List<String> = emptyList(),
)

data class UpdateRoleRequest(
    @field:NotBlank(message = "角色名称不能为空")
    @field:Size(max = 128, message = "角色名称不能超过 128 个字符")
    val roleName: String,
    val description: String? = null,
    val status: RoleStatus = RoleStatus.ACTIVE,
)

data class UpdateRolePermissionsRequest(
    val permissionCodes: List<String>,
)

data class PermissionNodeDto(
    val code: String,
    val displayName: String,
    val domain: String,
    val group: String,
    val sourceService: String,
    val status: PermissionStatus,
)

data class PermissionGroupDto(
    val group: String,
    val permissions: List<PermissionNodeDto>,
)

data class PermissionDomainDto(
    val domain: String,
    val groups: List<PermissionGroupDto>,
)

data class PermissionSyncItemRequest(
    @field:NotBlank(message = "权限编码不能为空")
    val code: String,
    @field:NotBlank(message = "权限展示名称不能为空")
    val displayName: String,
    @field:NotBlank(message = "业务域不能为空")
    val domain: String,
    @field:NotBlank(message = "权限分组不能为空")
    val group: String,
)

data class PermissionSyncRequest(
    @field:NotBlank(message = "服务名称不能为空")
    val serviceName: String,
    @field:Valid
    val permissions: List<PermissionSyncItemRequest> = emptyList(),
)

data class PermissionSyncResponse(
    val serviceName: String,
    val inserted: Int,
    val updated: Int,
    val unchanged: Int,
    val conflicted: List<String>,
)
