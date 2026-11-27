package cc.miaooo.waves.auth.bootstrap

import cc.miaooo.waves.auth.dto.PermissionSyncItemRequest
import cc.miaooo.waves.auth.dto.PermissionSyncRequest
import cc.miaooo.waves.auth.entity.SysRole
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.enum.RoleStatus
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.repository.RoleRepository
import cc.miaooo.waves.auth.repository.UserRepository
import cc.miaooo.waves.auth.repository.UserRoleRepository
import cc.miaooo.waves.auth.security.IamPermission
import cc.miaooo.waves.auth.service.IamService
import cc.miaooo.waves.auth.session.AuthBootstrapProperties
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Component
class AuthBootstrapInitializer(
    private val bootstrapService: AuthBootstrapService,
) {
    @EventListener(ApplicationReadyEvent::class)
    fun onReady() {
        bootstrapService.initializeDefaults()
    }
}

@Service
class AuthBootstrapService(
    private val userRepository: UserRepository,
    private val roleRepository: RoleRepository,
    private val userRoleRepository: UserRoleRepository,
    private val iamService: IamService,
    private val passwordEncoder: PasswordEncoder,
    private val bootstrapProperties: AuthBootstrapProperties,
) {

    @Transactional
    fun initializeDefaults() {
        val adminRole = ensureRole("ADMIN", "系统管理员", "拥有系统全量权限的内置超级管理员", builtIn = true)
        ensureRole("OPERATOR", "业务操作员", "拥有日常业务读写操作权限的内置角色", builtIn = true)
        ensureRole("VIEWER", "只读审计员", "仅具备只读查看权限的内置角色", builtIn = true)

        seedIamPermissions()

        if (userRepository.findAll().isEmpty()) {
            seedUser("U-ADMIN", "admin", "系统管理员", bootstrapProperties.adminPassword, adminRole.id!!)
            seedUser(
                "U-OPERATOR",
                "operator",
                "业务操作员",
                bootstrapProperties.operatorPassword,
                roleRepository.findByRoleCode("OPERATOR")!!.id!!,
            )
            seedUser(
                "U-VIEWER",
                "viewer",
                "只读审计员",
                bootstrapProperties.viewerPassword,
                roleRepository.findByRoleCode("VIEWER")!!.id!!,
            )
        }
    }

    private fun ensureRole(roleCode: String, roleName: String, description: String, builtIn: Boolean): SysRole =
        roleRepository.findByRoleCode(roleCode) ?: roleRepository.save(
            SysRole().apply {
                this.roleCode = roleCode
                this.roleName = roleName
                this.description = description
                this.builtIn = builtIn
                this.status = RoleStatus.ACTIVE
            },
        )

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
