package cc.miaooo.waves.auth.bootstrap

import cc.miaooo.waves.auth.dto.PermissionSyncItemRequest
import cc.miaooo.waves.auth.dto.PermissionSyncRequest
import cc.miaooo.waves.auth.entity.SysRole
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.enum.RoleStatus
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.repository.PermissionRepository
import cc.miaooo.waves.auth.repository.RolePermissionRepository
import cc.miaooo.waves.auth.repository.RoleRepository
import cc.miaooo.waves.auth.repository.UserRepository
import cc.miaooo.waves.auth.repository.UserRoleRepository
import cc.miaooo.waves.auth.security.IamPermission
import cc.miaooo.waves.auth.service.IamService
import cc.miaooo.waves.auth.session.AuthBootstrapProperties
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 使用 SmartInitializingSingleton 在 Tomcat 绑定端口并开始接收外部 HTTP 请求之前完成内置角色、
 * 种子账号与 IAM 权限的落库提交，彻底消除服务并发启动时 /api/iam/internal/permissions/sync
 * 抢先进入导致 OPERATOR / VIEWER 漏绑默认权限的竞态。
 */
@Component
class AuthBootstrapInitializer(
    private val bootstrapService: AuthBootstrapService,
) : SmartInitializingSingleton {

    override fun afterSingletonsInstantiated() {
        bootstrapService.initializeDefaults()
    }
}

@Service
class AuthBootstrapService(
    private val userRepository: UserRepository,
    private val roleRepository: RoleRepository,
    private val userRoleRepository: UserRoleRepository,
    private val permissionRepository: PermissionRepository,
    private val rolePermissionRepository: RolePermissionRepository,
    private val iamService: IamService,
    private val passwordEncoder: PasswordEncoder,
    private val bootstrapProperties: AuthBootstrapProperties,
) {

    @Transactional
    fun initializeDefaults() {
        val (adminRole, _) = ensureRole("ADMIN", "系统管理员", "拥有系统全量权限的内置超级管理员", builtIn = true)
        val (operatorRole, operatorCreated) = ensureRole("OPERATOR", "业务操作员", "拥有日常业务读写操作权限的内置角色", builtIn = true)
        val (viewerRole, viewerCreated) = ensureRole("VIEWER", "只读审计员", "仅具备只读查看权限的内置角色", builtIn = true)

        seedIamPermissions()

        // 兜底：若首次建角色前已有非 iam 权限入库，仅在角色新建时补齐默认授权（不覆盖后续人工调整）
        if (operatorCreated || viewerCreated) {
            backfillExistingBusinessPermissions(
                operatorRoleId = if (operatorCreated) operatorRole.id else null,
                viewerRoleId = if (viewerCreated) viewerRole.id else null,
            )
        }

        if (userRepository.findAll().isEmpty()) {
            seedUser("U-ADMIN", "admin", "系统管理员", bootstrapProperties.adminPassword, adminRole.id!!)
            seedUser(
                "U-OPERATOR",
                "operator",
                "业务操作员",
                bootstrapProperties.operatorPassword,
                operatorRole.id!!,
            )
            seedUser(
                "U-VIEWER",
                "viewer",
                "只读审计员",
                bootstrapProperties.viewerPassword,
                viewerRole.id!!,
            )
        }
    }

    private fun backfillExistingBusinessPermissions(operatorRoleId: Long?, viewerRoleId: Long?) {
        val existingPerms = permissionRepository.findAll()
        for (perm in existingPerms) {
            val permId = perm.id ?: continue
            if (perm.permCode.startsWith("iam:")) continue
            if (operatorRoleId != null) {
                rolePermissionRepository.addLinkIfAbsent(operatorRoleId, permId)
            }
            if (viewerRoleId != null && perm.permCode.endsWith(":read")) {
                rolePermissionRepository.addLinkIfAbsent(viewerRoleId, permId)
            }
        }
    }

    private fun ensureRole(
        roleCode: String,
        roleName: String,
        description: String,
        builtIn: Boolean,
    ): Pair<SysRole, Boolean> {
        val existing = roleRepository.findByRoleCode(roleCode)
        if (existing != null) return existing to false
        val created = roleRepository.save(
            SysRole().apply {
                this.roleCode = roleCode
                this.roleName = roleName
                this.description = description
                this.builtIn = builtIn
                this.status = RoleStatus.ACTIVE
            },
        )
        return created to true
    }

    private fun seedUser(userCode: String, username: String, displayName: String, rawPassword: String, roleId: Long) {
        val user = userRepository.save(
            SysUser().apply {
                this.userCode = userCode
                this.username = username
                this.displayName = displayName
                this.passwordHash = passwordEncoder.encode(rawPassword)
                this.status = UserStatus.ACTIVE
            },
        )
        userRoleRepository.addLinkIfAbsent(user.id!!, roleId)
    }

    private fun seedIamPermissions() {
        val items = IamPermission.entries.map { perm ->
            PermissionSyncItemRequest(
                code = perm.code,
                displayName = perm.displayName,
                domain = perm.domain,
                group = perm.group,
            )
        }
        iamService.syncPermissions(PermissionSyncRequest(serviceName = "waves-auth", permissions = items))
    }
}
