package cc.miaooo.waves.auth.service

import cc.miaooo.waves.auth.dto.CreateRoleRequest
import cc.miaooo.waves.auth.dto.CreateUserRequest
import cc.miaooo.waves.auth.dto.PermissionDomainDto
import cc.miaooo.waves.auth.dto.PermissionGroupDto
import cc.miaooo.waves.auth.dto.PermissionNodeDto
import cc.miaooo.waves.auth.dto.PermissionSyncItemRequest
import cc.miaooo.waves.auth.dto.PermissionSyncRequest
import cc.miaooo.waves.auth.dto.PermissionSyncResponse
import cc.miaooo.waves.auth.dto.ResetPasswordRequest
import cc.miaooo.waves.auth.dto.RoleDto
import cc.miaooo.waves.auth.dto.SessionInfoDto
import cc.miaooo.waves.auth.dto.UpdateRolePermissionsRequest
import cc.miaooo.waves.auth.dto.UpdateRoleRequest
import cc.miaooo.waves.auth.dto.UpdateUserRequest
import cc.miaooo.waves.auth.dto.UpdateUserRolesRequest
import cc.miaooo.waves.auth.dto.UpdateUserStatusRequest
import cc.miaooo.waves.auth.dto.UserSummaryDto
import cc.miaooo.waves.auth.entity.SysPermission
import cc.miaooo.waves.auth.entity.SysRole
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.enum.PermissionStatus
import cc.miaooo.waves.auth.enum.RoleStatus
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.repository.PermissionRepository
import cc.miaooo.waves.auth.repository.RolePermissionRepository
import cc.miaooo.waves.auth.repository.RoleRepository
import cc.miaooo.waves.auth.repository.UserRepository
import cc.miaooo.waves.auth.repository.UserRoleRepository
import cc.miaooo.waves.auth.session.SessionStore
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthHeaders
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.util.UUID

@Service
class IamService(
    private val userRepository: UserRepository,
    private val roleRepository: RoleRepository,
    private val permissionRepository: PermissionRepository,
    private val userRoleRepository: UserRoleRepository,
    private val rolePermissionRepository: RolePermissionRepository,
    private val sessionStore: SessionStore,
    private val passwordEncoder: PasswordEncoder,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun listUsers(keyword: String?, status: UserStatus?, page: Int, size: Int): PageResponse<UserSummaryDto> {
        val result = userRepository.search(keyword, status, PageRequest.of(page, size))
        val users = result.content
        val userIds = users.mapNotNull { it.id }
        val userRoleLinks = userRoleRepository.findByUserIds(userIds)
        val roleMap = roleRepository.findAllByIds(userRoleLinks.map { it.roleId }.distinct())
            .associateBy { it.id!! }
        val rolesByUserId = userRoleLinks.groupBy { it.userId }
            .mapValues { (_, links) -> links.mapNotNull { roleMap[it.roleId]?.roleCode }.sorted() }

        val items = users.map { user ->
            UserSummaryDto(
                userCode = user.userCode,
                username = user.username,
                displayName = user.displayName,
                status = user.status,
                roleCodes = rolesByUserId[user.id] ?: emptyList(),
                loginLocked = sessionStore.isLoginLocked(user.username),
                lastLoginAt = user.lastLoginAt,
                createdAt = user.createdAt,
                updatedAt = user.updatedAt,
            )
        }
        return PageResponse(
            content = items,
            total = result.totalElements,
            page = result.number,
            size = result.size,
        )
    }

    @Transactional
    fun createUser(request: CreateUserRequest): UserSummaryDto {
        val username = request.username.trim()
        if (userRepository.existsByUsername(username)) {
            throw BusinessException(BusinessException.IAM_USERNAME_DUPLICATE, "用户名已存在: $username")
        }
        val roles = resolveRoles(request.roleCodes)
        val userCode = generateUniqueUserCode()
        val saved = userRepository.save(
            SysUser().apply {
                this.userCode = userCode
                this.username = username
                this.displayName = request.displayName.trim()
                this.passwordHash = passwordEncoder.encode(request.password)
                this.status = UserStatus.ACTIVE
            },
        )
        if (roles.isNotEmpty()) {
            userRoleRepository.replaceForUser(saved.id!!, roles.mapNotNull { it.id })
        }
        return toUserSummary(saved, roles.map { it.roleCode }.sorted())
    }

    @Transactional
    fun updateUser(userCode: String, request: UpdateUserRequest): UserSummaryDto {
        val user = requireUser(userCode)
        user.displayName = request.displayName.trim()
        val saved = userRepository.save(user)
        sessionStore.evictUserAuthz(userCode)
        return toUserSummary(saved, loadRoleCodes(saved.id!!))
    }

    @Transactional
    fun updateUserStatus(userCode: String, request: UpdateUserStatusRequest, operatorUserCode: String?): UserSummaryDto {
        if (userCode == operatorUserCode && request.status == UserStatus.DISABLED) {
            throw BusinessException(BusinessException.IAM_CANNOT_DISABLE_SELF, "不允许禁用当前登录账号自己")
        }
        val user = requireUser(userCode)
        user.status = request.status
        val saved = userRepository.save(user)
        if (request.status == UserStatus.DISABLED) {
            sessionStore.kickAllSessions(userCode)
        } else {
            sessionStore.evictUserAuthz(userCode)
        }
        return toUserSummary(saved, loadRoleCodes(saved.id!!))
    }

    @Transactional
    fun resetPassword(userCode: String, request: ResetPasswordRequest) {
        val user = requireUser(userCode)
        user.passwordHash = passwordEncoder.encode(request.newPassword)
        userRepository.save(user)
        sessionStore.kickAllSessions(userCode)
    }

    @Transactional
    fun updateUserRoles(userCode: String, request: UpdateUserRolesRequest): UserSummaryDto {
        val user = requireUser(userCode)
        val roles = resolveRoles(request.roleCodes)
        userRoleRepository.replaceForUser(user.id!!, roles.mapNotNull { it.id })
        sessionStore.evictUserAuthz(userCode)
        return toUserSummary(user, roles.map { it.roleCode }.sorted())
    }

    fun listUserSessions(userCode: String, currentSessionId: String?): List<SessionInfoDto> {
        requireUser(userCode)
        return sessionStore.listUserSessions(userCode).map { record ->
            SessionInfoDto(
                sessionId = record.sessionId,
                loginAt = record.loginAt,
                lastActiveAt = record.lastActiveAt,
                maxExpireAt = record.maxExpireAt,
                ip = record.ip,
                userAgent = record.userAgent,
                current = record.sessionId == currentSessionId,
            )
        }
    }

    fun kickSession(userCode: String, sessionId: String, operatorUserCode: String?, currentSessionId: String?): Boolean {
        if (userCode == operatorUserCode && sessionId == currentSessionId) {
            throw BusinessException(BusinessException.IAM_CANNOT_DISABLE_SELF, "不允许踢掉当前登录会话自己")
        }
        requireUser(userCode)
        return sessionStore.kickSession(userCode, sessionId)
    }

    fun kickAllSessions(userCode: String, operatorUserCode: String?): Int {
        if (userCode == operatorUserCode) {
            throw BusinessException(BusinessException.IAM_CANNOT_DISABLE_SELF, "不允许踢掉当前登录账号自己")
        }
        requireUser(userCode)
        return sessionStore.kickAllSessions(userCode)
    }

    fun unlockLogin(userCode: String) {
        val user = requireUser(userCode)
        sessionStore.clearLoginFailure(user.username)
    }

    @Transactional(readOnly = true)
    fun listRoles(): List<RoleDto> {
        val roles = roleRepository.findAll().sortedBy { it.id ?: Long.MAX_VALUE }
        val roleIds = roles.mapNotNull { it.id }
        val rpLinks = rolePermissionRepository.findByRoleIds(roleIds)
        val permMap = permissionRepository.findAllByIds(rpLinks.map { it.permissionId }.distinct())
            .associateBy { it.id!! }
        val permsByRoleId = rpLinks.groupBy { it.roleId }
            .mapValues { (_, links) -> links.mapNotNull { permMap[it.permissionId]?.permCode }.sorted() }

        return roles.map { role ->
            val codes = if (role.roleCode == AuthHeaders.ROLE_ADMIN) {
                listOf(AuthHeaders.WILDCARD_PERMISSION)
            } else {
                permsByRoleId[role.id] ?: emptyList()
            }
            RoleDto(
                roleCode = role.roleCode,
                roleName = role.roleName,
                description = role.description,
                builtIn = role.builtIn,
                status = role.status,
                permissionCodes = codes,
                createdAt = role.createdAt,
                updatedAt = role.updatedAt,
            )
        }
    }

    @Transactional
    fun createRole(request: CreateRoleRequest): RoleDto {
        val roleCode = request.roleCode.trim().uppercase()
        if (roleRepository.existsByRoleCode(roleCode)) {
            throw BusinessException(BusinessException.IAM_ROLE_CODE_DUPLICATE, "角色编码已存在: $roleCode")
        }
        val perms = resolvePermissions(request.permissionCodes)
        val saved = roleRepository.save(
            SysRole().apply {
                this.roleCode = roleCode
                this.roleName = request.roleName.trim()
                this.description = request.description?.trim()
                this.builtIn = false
                this.status = RoleStatus.ACTIVE
            },
        )
        if (perms.isNotEmpty()) {
            rolePermissionRepository.replaceForRole(saved.id!!, perms.mapNotNull { it.id })
        }
        return RoleDto(
            roleCode = saved.roleCode,
            roleName = saved.roleName,
            description = saved.description,
            builtIn = saved.builtIn,
            status = saved.status,
            permissionCodes = perms.map { it.permCode }.sorted(),
            createdAt = saved.createdAt,
            updatedAt = saved.updatedAt,
        )
    }

    @Transactional
    fun updateRole(roleCode: String, request: UpdateRoleRequest): RoleDto {
        val role = requireRole(roleCode)
        if (role.builtIn && request.status == RoleStatus.DISABLED) {
            throw BusinessException(BusinessException.IAM_BUILT_IN_ROLE_IMMUTABLE, "内置角色不可禁用: $roleCode")
        }
        role.roleName = request.roleName.trim()
        role.description = request.description?.trim()
        role.status = request.status
        val saved = roleRepository.save(role)
        evictAuthzForRoleHolders(saved.id!!)
        return RoleDto(
            roleCode = saved.roleCode,
            roleName = saved.roleName,
            description = saved.description,
            builtIn = saved.builtIn,
            status = saved.status,
            permissionCodes = loadRolePermCodes(saved),
            createdAt = saved.createdAt,
            updatedAt = saved.updatedAt,
        )
    }

    @Transactional
    fun deleteRole(roleCode: String) {
        val role = requireRole(roleCode)
        if (role.builtIn) {
            throw BusinessException(BusinessException.IAM_BUILT_IN_ROLE_IMMUTABLE, "内置角色不可删除: $roleCode")
        }
        val roleId = role.id!!
        if (userRoleRepository.existsByRoleId(roleId)) {
            throw BusinessException(BusinessException.IAM_ROLE_IN_USE, "角色仍被用户使用，不可删除: $roleCode")
        }
        roleRepository.deleteById(roleId)
    }

    @Transactional
    fun updateRolePermissions(roleCode: String, request: UpdateRolePermissionsRequest): RoleDto {
        val role = requireRole(roleCode)
        if (role.roleCode == AuthHeaders.ROLE_ADMIN) {
            throw BusinessException(BusinessException.IAM_ADMIN_PERMISSIONS_IMMUTABLE, "超级管理员默认拥有全部权限，无需手工调整")
        }
        val perms = resolvePermissions(request.permissionCodes)
        rolePermissionRepository.replaceForRole(role.id!!, perms.mapNotNull { it.id })
        evictAuthzForRoleHolders(role.id!!)
        return RoleDto(
            roleCode = role.roleCode,
            roleName = role.roleName,
            description = role.description,
            builtIn = role.builtIn,
            status = role.status,
            permissionCodes = perms.map { it.permCode }.sorted(),
            createdAt = role.createdAt,
            updatedAt = role.updatedAt,
        )
    }

    @Transactional(readOnly = true)
    fun listPermissionsTree(): List<PermissionDomainDto> {
        val all = permissionRepository.findAll().sortedBy { it.permCode }
        return all.groupBy { it.domain }
            .toSortedMap()
            .map { (domain, domainPerms) ->
                val groups = domainPerms.groupBy { it.permGroup }
                    .map { (groupName, groupPerms) ->
                        PermissionGroupDto(
                            group = groupName,
                            permissions = groupPerms.map { perm ->
                                PermissionNodeDto(
                                    code = perm.permCode,
                                    displayName = perm.displayName,
                                    domain = perm.domain,
                                    group = perm.permGroup,
                                    sourceService = perm.sourceService,
                                    status = perm.status,
                                )
                            },
                        )
                    }
                PermissionDomainDto(domain = domain, groups = groups)
            }
    }

    @Transactional
    fun syncPermissions(request: PermissionSyncRequest): PermissionSyncResponse {
        val serviceName = request.serviceName.trim()
        val now = LocalDateTime.now()
        val deduplicated = linkedMapOf<String, PermissionSyncItemRequest>()
        for (raw in request.permissions) {
            val code = raw.code.trim()
            val normalized = raw.copy(
                code = code,
                displayName = raw.displayName.trim(),
                domain = raw.domain.trim(),
                group = raw.group.trim(),
            )
            val prev = deduplicated[code]
            if (prev != null && prev != normalized) {
                throw BusinessException(400, "上报请求内存在冲突的权限定义: code=$code")
            }
            deduplicated[code] = normalized
        }

        val operatorRole = roleRepository.findByRoleCode("OPERATOR")
        val viewerRole = roleRepository.findByRoleCode("VIEWER")
        var operatorPermAdded = false
        var viewerPermAdded = false

        var inserted = 0
        var updated = 0
        var unchanged = 0
        val conflicted = mutableListOf<String>()

        for (item in deduplicated.values) {
            val existing = permissionRepository.findByPermCode(item.code)
            if (existing == null) {
                val saved = permissionRepository.save(
                    SysPermission().apply {
                        this.permCode = item.code
                        this.displayName = item.displayName
                        this.domain = item.domain
                        this.permGroup = item.group
                        this.sourceService = serviceName
                        this.status = PermissionStatus.ACTIVE
                        this.lastReportedAt = now
                    },
                )
                inserted++
                // 仅对“全新出现”的非 iam 业务权限为内置角色自动补充默认授权；不覆盖既有手工调整
                if (!item.code.startsWith("iam:")) {
                    operatorRole?.id?.let { roleId ->
                        rolePermissionRepository.addLinkIfAbsent(roleId, saved.id!!)
                        operatorPermAdded = true
                    }
                    if (item.code.endsWith(":read")) {
                        viewerRole?.id?.let { roleId ->
                            rolePermissionRepository.addLinkIfAbsent(roleId, saved.id!!)
                            viewerPermAdded = true
                        }
                    }
                }
            } else if (existing.sourceService.isNotBlank() && existing.sourceService != serviceName) {
                log.error(
                    "权限编码跨服务冲突，拒绝覆盖: code={}, existingService={}, incomingService={}",
                    item.code,
                    existing.sourceService,
                    serviceName,
                )
                conflicted.add(item.code)
            } else {
                val metaChanged = existing.displayName != item.displayName ||
                    existing.domain != item.domain ||
                    existing.permGroup != item.group ||
                    existing.sourceService != serviceName ||
                    existing.status != PermissionStatus.ACTIVE
                existing.displayName = item.displayName
                existing.domain = item.domain
                existing.permGroup = item.group
                existing.sourceService = serviceName
                existing.status = PermissionStatus.ACTIVE
                existing.lastReportedAt = now
                permissionRepository.save(existing)
                if (metaChanged) updated++ else unchanged++
            }
        }

        if (operatorPermAdded && operatorRole?.id != null) {
            evictAuthzForRoleHolders(operatorRole.id!!)
        }
        if (viewerPermAdded && viewerRole?.id != null) {
            evictAuthzForRoleHolders(viewerRole.id!!)
        }

        return PermissionSyncResponse(
            serviceName = serviceName,
            inserted = inserted,
            updated = updated,
            unchanged = unchanged,
            conflicted = conflicted,
        )
    }

    private fun evictAuthzForRoleHolders(roleId: Long) {
        val userIds = userRoleRepository.findByRoleId(roleId).map { it.userId }.distinct()
        if (userIds.isEmpty()) return
        val userCodes = userRepository.findAllByIds(userIds).map { it.userCode }
        sessionStore.evictUsersAuthz(userCodes)
    }

    private fun requireUser(userCode: String): SysUser =
        userRepository.findByUserCode(userCode)
            ?: throw BusinessException(BusinessException.IAM_USER_NOT_FOUND, "用户不存在: $userCode")

    private fun requireRole(roleCode: String): SysRole =
        roleRepository.findByRoleCode(roleCode)
            ?: throw BusinessException(BusinessException.IAM_ROLE_NOT_FOUND, "角色不存在: $roleCode")

    private fun resolveRoles(roleCodes: List<String>): List<SysRole> {
        val uniqueCodes = roleCodes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (uniqueCodes.isEmpty()) return emptyList()
        val found = roleRepository.findByRoleCodes(uniqueCodes)
        val byCode = found.associateBy { it.roleCode }
        val missing = uniqueCodes.firstOrNull { it !in byCode }
        if (missing != null) {
            throw BusinessException(BusinessException.IAM_ROLE_NOT_FOUND, "角色不存在: $missing")
        }
        return uniqueCodes.map { byCode.getValue(it) }
    }

    private fun resolvePermissions(permCodes: List<String>): List<cc.miaooo.waves.auth.entity.SysPermission> {
        val uniqueCodes = permCodes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (uniqueCodes.isEmpty()) return emptyList()
        val found = permissionRepository.findByPermCodes(uniqueCodes)
        val byCode = found.associateBy { it.permCode }
        val missing = uniqueCodes.firstOrNull { it !in byCode }
        if (missing != null) {
            throw BusinessException(BusinessException.IAM_PERMISSION_NOT_FOUND, "权限编码不存在: $missing")
        }
        return uniqueCodes.map { byCode.getValue(it) }
    }

    private fun loadRoleCodes(userId: Long): List<String> {
        val roleIds = userRoleRepository.findByUserId(userId).map { it.roleId }
        return roleRepository.findAllByIds(roleIds).map { it.roleCode }.sorted()
    }

    private fun loadRolePermCodes(role: SysRole): List<String> {
        if (role.roleCode == AuthHeaders.ROLE_ADMIN) return listOf(AuthHeaders.WILDCARD_PERMISSION)
        val permIds = rolePermissionRepository.findByRoleId(role.id!!).map { it.permissionId }
        return permissionRepository.findAllByIds(permIds).map { it.permCode }.sorted()
    }

    private fun toUserSummary(user: SysUser, roleCodes: List<String>) = UserSummaryDto(
        userCode = user.userCode,
        username = user.username,
        displayName = user.displayName,
        status = user.status,
        roleCodes = roleCodes,
        loginLocked = sessionStore.isLoginLocked(user.username),
        lastLoginAt = user.lastLoginAt,
        createdAt = user.createdAt,
        updatedAt = user.updatedAt,
    )

    private fun generateUniqueUserCode(): String {
        repeat(5) {
            val code = "U-" + UUID.randomUUID().toString().replace("-", "").take(10).uppercase()
            if (!userRepository.existsByUserCode(code)) return code
        }
        return "U-" + System.currentTimeMillis().toString(36).uppercase()
    }
}
