package cc.miaooo.waves.auth.service

import cc.miaooo.waves.auth.dto.CreateRoleRequest
import cc.miaooo.waves.auth.dto.CreateUserRequest
import cc.miaooo.waves.auth.dto.PermissionSyncItemRequest
import cc.miaooo.waves.auth.dto.PermissionSyncRequest
import cc.miaooo.waves.auth.dto.ResetPasswordRequest
import cc.miaooo.waves.auth.dto.UpdateRolePermissionsRequest
import cc.miaooo.waves.auth.dto.UpdateRoleRequest
import cc.miaooo.waves.auth.dto.UpdateUserRequest
import cc.miaooo.waves.auth.dto.UpdateUserRolesRequest
import cc.miaooo.waves.auth.dto.UpdateUserStatusRequest
import cc.miaooo.waves.auth.entity.SysPermission
import cc.miaooo.waves.auth.entity.SysRole
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.enum.PermissionStatus
import cc.miaooo.waves.auth.enum.RoleStatus
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.repository.InMemoryPermissionRepository
import cc.miaooo.waves.auth.repository.InMemoryRolePermissionRepository
import cc.miaooo.waves.auth.repository.InMemoryRoleRepository
import cc.miaooo.waves.auth.repository.InMemoryUserRepository
import cc.miaooo.waves.auth.repository.InMemoryUserRoleRepository
import cc.miaooo.waves.auth.session.AuthSessionProperties
import cc.miaooo.waves.auth.session.InMemorySessionStore
import cc.miaooo.waves.auth.session.SessionRecord
import cc.miaooo.waves.auth.session.UserAuthzSnapshot
import cc.miaooo.waves.common.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * #73 IamService 单测：用户/角色 CRUD、权限绑定与聚合、动态权限树、
 * 用户禁用与在线会话踢下线联动、自操作保护与内置角色不可变约束。
 * （权限上报 syncPermissions 场景已由 AuthServiceTest 覆盖，此处不重复）
 */
@Tag("auth")
class IamServiceTest {

    private class MutableClock(private var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = current
    }

    private val encoder = BCryptPasswordEncoder()
    private lateinit var clock: MutableClock
    private lateinit var userRepo: InMemoryUserRepository
    private lateinit var roleRepo: InMemoryRoleRepository
    private lateinit var permRepo: InMemoryPermissionRepository
    private lateinit var userRoleRepo: InMemoryUserRoleRepository
    private lateinit var rolePermRepo: InMemoryRolePermissionRepository
    private lateinit var sessionStore: InMemorySessionStore
    private lateinit var service: IamService

    @BeforeEach
    fun setUp() {
        clock = MutableClock(Instant.parse("2026-11-28T08:00:00Z"))
        userRepo = InMemoryUserRepository()
        roleRepo = InMemoryRoleRepository()
        permRepo = InMemoryPermissionRepository()
        userRoleRepo = InMemoryUserRoleRepository()
        rolePermRepo = InMemoryRolePermissionRepository()
        sessionStore = InMemorySessionStore(
            AuthSessionProperties().apply {
                ttlSeconds = 3600L
                maxLifetimeSeconds = 7200L
                slidingRenewThresholdSeconds = 600L
                authzCacheTtlSeconds = 1800L
                loginFailMaxAttempts = 5
                loginFailLockSeconds = 900L
            },
            clock,
        )
        service = IamService(userRepo, roleRepo, permRepo, userRoleRepo, rolePermRepo, sessionStore, encoder)

        roleRepo.save(SysRole().apply {
            roleCode = "ADMIN"; roleName = "管理员"; builtIn = true; status = RoleStatus.ACTIVE
        })
        val opRole = roleRepo.save(SysRole().apply {
            roleCode = "OPERATOR"; roleName = "操作员"; builtIn = true; status = RoleStatus.ACTIVE
        })
        val readPerm = permRepo.save(SysPermission().apply {
            permCode = "goods:sku:read"; displayName = "查看SKU"; domain = "goods"
            permGroup = "SKU"; sourceService = "waves-goods"; status = PermissionStatus.ACTIVE
        })
        val orderRead = permRepo.save(SysPermission().apply {
            permCode = "order:read"; displayName = "查看订单"; domain = "order"
            permGroup = "订单"; sourceService = "waves-order"; status = PermissionStatus.ACTIVE
        })
        rolePermRepo.addLinkIfAbsent(opRole.id!!, readPerm.id!!)
        rolePermRepo.addLinkIfAbsent(opRole.id!!, orderRead.id!!)

        userRepo.save(SysUser().apply {
            userCode = "U-ADMIN"; username = "admin"; displayName = "Admin"
            passwordHash = encoder.encode("Secret123"); status = UserStatus.ACTIVE
        })
        val op = userRepo.save(SysUser().apply {
            userCode = "U-OP"; username = "operator"; displayName = "Operator"
            passwordHash = encoder.encode("OpSecret123"); status = UserStatus.ACTIVE
        })
        userRoleRepo.addLinkIfAbsent(op.id!!, opRole.id!!)
    }

    private fun givenOperatorSessions(count: Int): List<String> =
        (1..count).map { index ->
            val sessionId = "sid-$index"
            sessionStore.createSession(
                "token-hash-$index",
                SessionRecord(
                    sessionId = sessionId,
                    userCode = "U-OP",
                    username = "operator",
                    displayName = "Operator",
                    loginAt = clock.instant().toEpochMilli(),
                    lastActiveAt = clock.instant().toEpochMilli(),
                    maxExpireAt = clock.instant().plusSeconds(3600).toEpochMilli(),
                    ip = "10.0.0.$index",
                    userAgent = "JUnit",
                ),
            )
            sessionId
        }

    // ———— 用户 CRUD ————

    @Test
    @DisplayName("createUser：成功建档并绑定角色，密码落库为密文")
    fun shouldCreateUserWithRoles() {
        val response = service.createUser(
            CreateUserRequest(
                username = " alice ",
                displayName = "Alice",
                password = "AliceSecret1",
                roleCodes = listOf("OPERATOR"),
            ),
        )

        assertThat(response.username).isEqualTo("alice")
        assertThat(response.status).isEqualTo(UserStatus.ACTIVE)
        assertThat(response.roleCodes).containsExactly("OPERATOR")
        assertThat(response.loginLocked).isFalse()

        val saved = userRepo.findByUsername("alice")!!
        assertThat(saved.passwordHash).isNotEqualTo("AliceSecret1")
        assertThat(encoder.matches("AliceSecret1", saved.passwordHash)).isTrue()
    }

    @Test
    @DisplayName("createUser：用户名重复被拒绝 8006，不产生新档")
    fun shouldRejectDuplicateUsername() {
        val e = assertThrows<BusinessException> {
            service.createUser(CreateUserRequest("admin", "冒名", "Whatever1"))
        }
        assertEquals(BusinessException.IAM_USERNAME_DUPLICATE, e.code)
        assertThat(userRepo.findAll()).hasSize(2)
    }

    @Test
    @DisplayName("createUser：绑定的角色编码不存在被拒绝 8008")
    fun shouldRejectUnknownRoleOnCreateUser() {
        val e = assertThrows<BusinessException> {
            service.createUser(CreateUserRequest("bob", "Bob", "BobSecret1", roleCodes = listOf("GHOST")))
        }
        assertEquals(BusinessException.IAM_ROLE_NOT_FOUND, e.code)
        assertThat(userRepo.findByUsername("bob")).isNull()
    }

    @Test
    @DisplayName("listUsers：按关键字与状态过滤，聚合用户角色编码")
    fun shouldSearchUsersWithAggregatedRoles() {
        service.createUser(CreateUserRequest("bob", "Bob", "BobSecret1"))
        service.createUser(CreateUserRequest("alice", "Alice", "AliceSecret1", roleCodes = listOf("OPERATOR")))

        val byKeyword = service.listUsers("ali", null, page = 0, size = 10)
        assertThat(byKeyword.total).isEqualTo(1)
        assertThat(byKeyword.content.single().username).isEqualTo("alice")
        assertThat(byKeyword.content.single().roleCodes).containsExactly("OPERATOR")

        val bob = userRepo.findByUsername("bob")!!
        bob.status = UserStatus.DISABLED
        userRepo.save(bob)

        val activeOnly = service.listUsers(null, UserStatus.ACTIVE, page = 0, size = 10)
        assertThat(activeOnly.content.map { it.username }).containsExactlyInAnyOrder("admin", "operator", "alice")
    }

    @Test
    @DisplayName("updateUser：改名成功并驱逐该用户授权缓存")
    fun shouldUpdateUserAndEvictAuthzCache() {
        sessionStore.saveUserAuthz(
            UserAuthzSnapshot(
                userCode = "U-OP", status = UserStatus.ACTIVE,
                roles = setOf("OPERATOR"), permissions = setOf("goods:sku:read"),
            ),
        )
        assertThat(sessionStore.getUserAuthz("U-OP")).isNotNull

        val response = service.updateUser("U-OP", UpdateUserRequest(displayName = "操作员甲"))

        assertThat(response.displayName).isEqualTo("操作员甲")
        assertThat(sessionStore.getUserAuthz("U-OP")).isNull()

        val e = assertThrows<BusinessException> {
            service.updateUser("U-404", UpdateUserRequest(displayName = "x"))
        }
        assertEquals(BusinessException.IAM_USER_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateUserStatus：禁用用户联动踢下线全部在线会话")
    fun shouldKickAllSessionsWhenUserDisabled() {
        givenOperatorSessions(3)
        assertThat(service.listUserSessions("U-OP", null)).hasSize(3)

        val response = service.updateUserStatus("U-OP", UpdateUserStatusRequest(UserStatus.DISABLED), "U-ADMIN")

        assertThat(response.status).isEqualTo(UserStatus.DISABLED)
        assertThat(service.listUserSessions("U-OP", null)).isEmpty()
    }

    @Test
    @DisplayName("updateUserStatus：重新启用不恢复已踢会话、仅刷新授权缓存")
    fun shouldNotRestoreSessionsWhenReEnabled() {
        givenOperatorSessions(2)

        service.updateUserStatus("U-OP", UpdateUserStatusRequest(UserStatus.DISABLED), "U-ADMIN")
        service.updateUserStatus("U-OP", UpdateUserStatusRequest(UserStatus.ACTIVE), "U-ADMIN")

        assertThat(userRepo.findByUserCode("U-OP")!!.status).isEqualTo(UserStatus.ACTIVE)
        assertThat(service.listUserSessions("U-OP", null)).isEmpty()
    }

    @Test
    @DisplayName("updateUserStatus：禁用当前登录账号自己被拒绝 8012")
    fun shouldRejectDisablingSelf() {
        val e = assertThrows<BusinessException> {
            service.updateUserStatus("U-ADMIN", UpdateUserStatusRequest(UserStatus.DISABLED), "U-ADMIN")
        }
        assertEquals(BusinessException.IAM_CANNOT_DISABLE_SELF, e.code)
        assertThat(userRepo.findByUserCode("U-ADMIN")!!.status).isEqualTo(UserStatus.ACTIVE)
    }

    @Test
    @DisplayName("resetPassword：新密码生效并踢掉该用户全部会话")
    fun shouldResetPasswordAndKickSessions() {
        givenOperatorSessions(2)

        service.resetPassword("U-OP", ResetPasswordRequest("NewSecret99"))

        val saved = userRepo.findByUserCode("U-OP")!!
        assertThat(encoder.matches("NewSecret99", saved.passwordHash)).isTrue()
        assertThat(service.listUserSessions("U-OP", null)).isEmpty()
    }

    @Test
    @DisplayName("updateUserRoles：整体替换角色绑定并返回排序后的角色编码")
    fun shouldReplaceUserRoles() {
        val response = service.updateUserRoles("U-OP", UpdateUserRolesRequest(emptyList()))

        assertThat(response.roleCodes).isEmpty()
        assertThat(service.listUsers(null, null, 0, 10).content.single { it.username == "operator" }.roleCodes)
            .isEmpty()
    }

    // ———— 会话管理 ————

    @Test
    @DisplayName("listUserSessions：标记当前会话（current），其余为 false")
    fun shouldMarkCurrentSessionInList() {
        val sessionIds = givenOperatorSessions(2)

        val sessions = service.listUserSessions("U-OP", sessionIds[1])

        assertThat(sessions).hasSize(2)
        assertThat(sessions.single { it.sessionId == sessionIds[1] }.current).isTrue()
        assertThat(sessions.single { it.sessionId == sessionIds[0] }.current).isFalse()
    }

    @Test
    @DisplayName("kickSession：踢掉自己当前会话被拒绝 8012，踢他人会话成功")
    fun shouldKickSpecificSessionWithSelfProtection() {
        val sessionIds = givenOperatorSessions(2)

        val e = assertThrows<BusinessException> {
            service.kickSession("U-OP", sessionIds[0], "U-OP", sessionIds[0])
        }
        assertEquals(BusinessException.IAM_CANNOT_DISABLE_SELF, e.code)

        val kicked = service.kickSession("U-OP", sessionIds[0], "U-ADMIN", null)
        assertThat(kicked).isTrue()
        assertThat(service.listUserSessions("U-OP", null).map { it.sessionId }).containsExactly(sessionIds[1])
    }

    @Test
    @DisplayName("kickAllSessions：踢自己被拒绝 8012，管理员批量踢返回会话数")
    fun shouldKickAllSessionsWithSelfProtection() {
        givenOperatorSessions(3)

        val e = assertThrows<BusinessException> { service.kickAllSessions("U-OP", "U-OP") }
        assertEquals(BusinessException.IAM_CANNOT_DISABLE_SELF, e.code)
        assertThat(service.listUserSessions("U-OP", null)).hasSize(3)

        val kicked = service.kickAllSessions("U-OP", "U-ADMIN")
        assertThat(kicked).isEqualTo(3)
        assertThat(service.listUserSessions("U-OP", null)).isEmpty()
    }

    @Test
    @DisplayName("unlockLogin：清除登录失败锁定的用户名维度计数")
    fun shouldClearLoginFailureOnUnlock() {
        repeat(5) { sessionStore.recordLoginFailure("operator") }
        assertThat(sessionStore.isLoginLocked("operator")).isTrue()

        service.unlockLogin("U-OP")

        assertThat(sessionStore.isLoginLocked("operator")).isFalse()
    }

    // ———— 角色 CRUD 与权限绑定 ————

    @Test
    @DisplayName("createRole：编码去空格并统一大写，成功绑定权限")
    fun shouldCreateRoleWithNormalizedCodeAndPermissions() {
        val response = service.createRole(
            CreateRoleRequest(
                roleCode = " auditor ",
                roleName = "审计员",
                permissionCodes = listOf("goods:sku:read", "order:read"),
            ),
        )

        assertThat(response.roleCode).isEqualTo("AUDITOR")
        assertThat(response.builtIn).isFalse()
        assertThat(response.permissionCodes).containsExactly("goods:sku:read", "order:read")
    }

    @Test
    @DisplayName("createRole：编码重复被拒绝 8009")
    fun shouldRejectDuplicateRoleCode() {
        val e = assertThrows<BusinessException> {
            service.createRole(CreateRoleRequest("operator", "重复角色"))
        }
        assertEquals(BusinessException.IAM_ROLE_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("updateRole：非内置角色可改名与启停，返回聚合权限编码")
    fun shouldUpdateNonBuiltInRole() {
        service.createRole(CreateRoleRequest("AUDITOR", "审计员", permissionCodes = listOf("order:read")))

        val response = service.updateRole("AUDITOR", UpdateRoleRequest(roleName = "审计员甲", status = RoleStatus.DISABLED))

        assertThat(response.roleName).isEqualTo("审计员甲")
        assertThat(response.status).isEqualTo(RoleStatus.DISABLED)
        assertThat(response.permissionCodes).containsExactly("order:read")
    }

    @Test
    @DisplayName("updateRole：内置角色禁用被拒绝 8010")
    fun shouldRejectDisablingBuiltInRole() {
        val e = assertThrows<BusinessException> {
            service.updateRole("OPERATOR", UpdateRoleRequest(roleName = "操作员", status = RoleStatus.DISABLED))
        }
        assertEquals(BusinessException.IAM_BUILT_IN_ROLE_IMMUTABLE, e.code)
        assertThat(roleRepo.findByRoleCode("OPERATOR")!!.status).isEqualTo(RoleStatus.ACTIVE)
    }

    @Test
    @DisplayName("deleteRole：内置角色、仍被用户使用的角色不可删除，闲置角色可删")
    fun shouldProtectBuiltInAndInUseRoleFromDeletion() {
        val builtIn = assertThrows<BusinessException> { service.deleteRole("OPERATOR") }
        assertEquals(BusinessException.IAM_BUILT_IN_ROLE_IMMUTABLE, builtIn.code)

        // 非内置但仍有用户绑定 → 8011
        service.createRole(CreateRoleRequest("AUDITOR", "审计员"))
        service.updateUserRoles("U-OP", UpdateUserRolesRequest(listOf("OPERATOR", "AUDITOR")))
        val inUse = assertThrows<BusinessException> { service.deleteRole("AUDITOR") }
        assertEquals(BusinessException.IAM_ROLE_IN_USE, inUse.code)

        // 解绑后删除成功
        service.updateUserRoles("U-OP", UpdateUserRolesRequest(listOf("OPERATOR")))
        service.deleteRole("AUDITOR")
        assertThat(roleRepo.findByRoleCode("AUDITOR")).isNull()
    }

    @Test
    @DisplayName("updateRolePermissions：ADMIN 角色权限不可调整 8014，未知权限 8013")
    fun shouldRejectAdminPermissionAdjustmentAndUnknownPermission() {
        val admin = assertThrows<BusinessException> {
            service.updateRolePermissions("ADMIN", UpdateRolePermissionsRequest(listOf("goods:sku:read")))
        }
        assertEquals(BusinessException.IAM_ADMIN_PERMISSIONS_IMMUTABLE, admin.code)

        val unknown = assertThrows<BusinessException> {
            service.updateRolePermissions("OPERATOR", UpdateRolePermissionsRequest(listOf("ghost:perm")))
        }
        assertEquals(BusinessException.IAM_PERMISSION_NOT_FOUND, unknown.code)
    }

    @Test
    @DisplayName("updateRolePermissions：整体替换生效并驱逐角色持有者的授权缓存")
    fun shouldReplaceRolePermissionsAndEvictHoldersAuthz() {
        sessionStore.saveUserAuthz(
            UserAuthzSnapshot(
                userCode = "U-OP", status = UserStatus.ACTIVE,
                roles = setOf("OPERATOR"), permissions = setOf("goods:sku:read"),
            ),
        )

        val response = service.updateRolePermissions("OPERATOR", UpdateRolePermissionsRequest(listOf("order:read")))

        assertThat(response.permissionCodes).containsExactly("order:read")
        assertThat(sessionStore.getUserAuthz("U-OP")).isNull()
    }

    @Test
    @DisplayName("listRoles：ADMIN 角色以通配权限 * 展示，普通角色聚合绑定权限")
    fun shouldListRolesWithAdminWildcard() {
        val roles = service.listRoles().associateBy { it.roleCode }

        assertThat(roles.getValue("ADMIN").permissionCodes).containsExactly("*")
        assertThat(roles.getValue("OPERATOR").permissionCodes)
            .containsExactly("goods:sku:read", "order:read")
    }

    // ———— 动态权限树 ————

    @Test
    @DisplayName("listPermissionsTree：按业务域分组聚合权限节点，域间按编码排序")
    fun shouldAggregatePermissionTreeByDomain() {
        val tree = service.listPermissionsTree()

        assertThat(tree.map { it.domain }).containsExactly("goods", "order")
        val goods = tree.first()
        assertThat(goods.groups).hasSize(1)
        assertThat(goods.groups.single().group).isEqualTo("SKU")
        val node = goods.groups.single().permissions.single()
        assertThat(node.code).isEqualTo("goods:sku:read")
        assertThat(node.displayName).isEqualTo("查看SKU")
        assertThat(node.sourceService).isEqualTo("waves-goods")
        assertThat(node.status).isEqualTo(PermissionStatus.ACTIVE)
    }

    @Test
    @DisplayName("syncPermissions：上报后权限树动态扩充分组，重复上报幂等去重")
    fun shouldGrowPermissionTreeAfterSync() {
        assertThat(service.listPermissionsTree()).hasSize(2)

        service.syncPermissions(
            PermissionSyncRequest(
                serviceName = "waves-inventory",
                permissions = listOf(
                    PermissionSyncItemRequest("inventory:read", "查看库存", "inventory", "库存"),
                ),
            ),
        )
        // 重复上报：无新增（unchanged=1），树不重复膨胀
        val second = service.syncPermissions(
            PermissionSyncRequest(
                serviceName = "waves-inventory",
                permissions = listOf(
                    PermissionSyncItemRequest("inventory:read", "查看库存", "inventory", "库存"),
                ),
            ),
        )

        assertThat(second.inserted).isZero()
        assertThat(second.unchanged).isEqualTo(1)
        val domains = service.listPermissionsTree().map { it.domain }
        assertThat(domains).containsExactly("goods", "inventory", "order")
    }
}
