package cc.miaooo.waves.auth.service

import cc.miaooo.waves.auth.dto.ChangePasswordRequest
import cc.miaooo.waves.auth.dto.LoginRequest
import cc.miaooo.waves.auth.dto.PermissionSyncItemRequest
import cc.miaooo.waves.auth.dto.PermissionSyncRequest
import cc.miaooo.waves.auth.dto.UpdateRolePermissionsRequest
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
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthProperties
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class AuthServiceTest {

    private class MutableClock(private var current: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = current
        fun advanceSeconds(seconds: Long) {
            current = current.plusSeconds(seconds)
        }
    }

    private lateinit var clock: MutableClock
    private lateinit var userRepo: InMemoryUserRepository
    private lateinit var roleRepo: InMemoryRoleRepository
    private lateinit var permRepo: InMemoryPermissionRepository
    private lateinit var userRoleRepo: InMemoryUserRoleRepository
    private lateinit var rolePermRepo: InMemoryRolePermissionRepository
    private lateinit var sessionProps: AuthSessionProperties
    private lateinit var sessionStore: InMemorySessionStore
    private lateinit var authService: AuthService
    private lateinit var iamService: IamService
    private val encoder = BCryptPasswordEncoder()

    @BeforeEach
    fun setUp() {
        clock = MutableClock(Instant.parse("2026-11-27T12:00:00Z"))
        userRepo = InMemoryUserRepository()
        roleRepo = InMemoryRoleRepository()
        permRepo = InMemoryPermissionRepository()
        userRoleRepo = InMemoryUserRoleRepository()
        rolePermRepo = InMemoryRolePermissionRepository()
        sessionProps = AuthSessionProperties().apply {
            ttlSeconds = 3600L
            maxLifetimeSeconds = 7200L
            slidingRenewThresholdSeconds = 600L
            authzCacheTtlSeconds = 1800L
            loginFailMaxAttempts = 5
            loginFailLockSeconds = 900L
        }
        sessionStore = InMemorySessionStore(sessionProps, clock)
        authService = AuthService(
            userRepo,
            roleRepo,
            permRepo,
            userRoleRepo,
            rolePermRepo,
            sessionStore,
            encoder,
            sessionProps,
            WavesAuthProperties(),
            clock,
        )
        iamService = IamService(
            userRepo,
            roleRepo,
            permRepo,
            userRoleRepo,
            rolePermRepo,
            sessionStore,
            encoder,
        )

        val adminRole = roleRepo.save(SysRole().apply {
            roleCode = "ADMIN"
            roleName = "管理员"
            builtIn = true
            status = RoleStatus.ACTIVE
        })
        val opRole = roleRepo.save(SysRole().apply {
            roleCode = "OPERATOR"
            roleName = "操作员"
            builtIn = true
            status = RoleStatus.ACTIVE
        })
        val viewerRole = roleRepo.save(SysRole().apply {
            roleCode = "VIEWER"
            roleName = "只读"
            builtIn = true
            status = RoleStatus.ACTIVE
        })
        val readPerm = permRepo.save(SysPermission().apply {
            permCode = "goods:sku:read"
            displayName = "查看SKU"
            domain = "goods"
            permGroup = "SKU"
            sourceService = "waves-goods"
            status = PermissionStatus.ACTIVE
        })
        val writePerm = permRepo.save(SysPermission().apply {
            permCode = "goods:sku:write"
            displayName = "编辑SKU"
            domain = "goods"
            permGroup = "SKU"
            sourceService = "waves-goods"
            status = PermissionStatus.ACTIVE
        })
        rolePermRepo.addLinkIfAbsent(opRole.id!!, readPerm.id!!)
        rolePermRepo.addLinkIfAbsent(opRole.id!!, writePerm.id!!)
        rolePermRepo.addLinkIfAbsent(viewerRole.id!!, readPerm.id!!)

        val admin = userRepo.save(SysUser().apply {
            userCode = "U-ADMIN"
            username = "admin"
            displayName = "Admin"
            passwordHash = encoder.encode("Secret123")
            status = UserStatus.ACTIVE
        })
        userRoleRepo.addLinkIfAbsent(admin.id!!, adminRole.id!!)

        val op = userRepo.save(SysUser().apply {
            userCode = "U-OP"
            username = "operator"
            displayName = "Operator"
            passwordHash = encoder.encode("OpSecret123")
            status = UserStatus.ACTIVE
        })
        userRoleRepo.addLinkIfAbsent(op.id!!, opRole.id!!)
    }

    @Test
    fun `login fails 5 times locks new logins without kicking existing active session and admin can unlock`() {
        val login = authService.login(LoginRequest("admin", "Secret123"), "127.0.0.1", "JUnit")
        assertThat(authService.introspect(login.token).valid).isTrue()

        repeat(5) {
            assertThatThrownBy {
                authService.login(LoginRequest("admin", "WrongPass"), "127.0.0.1", "Attacker")
            }.isInstanceOf(BusinessException::class.java)
                .extracting("code").isEqualTo(BusinessException.AUTH_INVALID_CREDENTIALS)
        }

        // 6th login attempt is locked
        assertThatThrownBy {
            authService.login(LoginRequest("admin", "Secret123"), "127.0.0.1", "JUnit")
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.AUTH_ACCOUNT_LOCKED)

        // Existing session MUST remain active (no DoS kick)
        assertThat(authService.introspect(login.token).valid).isTrue()

        // Admin unlock restores login immediately
        iamService.unlockLogin("U-ADMIN")
        val login2 = authService.login(LoginRequest("admin", "Secret123"), "127.0.0.1", "JUnit")
        assertThat(authService.introspect(login2.token).valid).isTrue()
    }

    @Test
    fun `disabling user returns 8002 on login and kicks all sessions immediately`() {
        val login = authService.login(LoginRequest("operator", "OpSecret123"), null, null)
        assertThat(authService.introspect(login.token).valid).isTrue()

        iamService.updateUserStatus("U-OP", UpdateUserStatusRequest(UserStatus.DISABLED), "U-ADMIN")

        assertThat(authService.introspect(login.token).valid).isFalse()
        assertThatThrownBy {
            authService.login(LoginRequest("operator", "OpSecret123"), null, null)
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.AUTH_ACCOUNT_DISABLED)
    }

    @Test
    fun `single session kick leaves other sessions alive`() {
        val s1 = authService.login(LoginRequest("operator", "OpSecret123"), "10.0.0.1", "Chrome")
        val s2 = authService.login(LoginRequest("operator", "OpSecret123"), "10.0.0.2", "Firefox")

        val sessions = iamService.listUserSessions("U-OP", null)
        assertThat(sessions).hasSize(2)
        val firstSessionId = authService.introspect(s1.token).sessionId!!

        val kicked = iamService.kickSession("U-OP", firstSessionId, "U-ADMIN", null)
        assertThat(kicked).isTrue()
        assertThat(authService.introspect(s1.token).valid).isFalse()
        assertThat(authService.introspect(s2.token).valid).isTrue()
    }

    @Test
    fun `changing password kicks all sessions immediately`() {
        val s1 = authService.login(LoginRequest("operator", "OpSecret123"), null, null)
        val s2 = authService.login(LoginRequest("operator", "OpSecret123"), null, null)

        authService.changePassword(
            AuthPrincipal(type = PrincipalType.USER, userCode = "U-OP", username = "operator"),
            ChangePasswordRequest("OpSecret123", "NewSecret456"),
        )

        assertThat(authService.introspect(s1.token).valid).isFalse()
        assertThat(authService.introspect(s2.token).valid).isFalse()
        assertThat(authService.login(LoginRequest("operator", "NewSecret456"), null, null).user.username)
            .isEqualTo("operator")
    }

    @Test
    fun `sliding renewal extends session TTL within maxLifetime and expires past maxLifetime`() {
        val login = authService.login(LoginRequest("operator", "OpSecret123"), null, null)

        // Advance 3000s (< ttl 3600s, > sliding threshold 600s) -> renews TTL
        clock.advanceSeconds(3000L)
        assertThat(authService.introspect(login.token).valid).isTrue()

        // Advance another 3000s (total 6000s < maxLifetime 7200s) -> still valid because renewed!
        clock.advanceSeconds(3000L)
        assertThat(authService.introspect(login.token).valid).isTrue()

        // Advance past maxLifetime (total 7201s) -> hard expiration
        clock.advanceSeconds(1201L)
        assertThat(authService.introspect(login.token).valid).isFalse()
    }

    @Test
    fun `updating user roles evicts authz cache immediately without dropping session`() {
        val login = authService.login(LoginRequest("operator", "OpSecret123"), null, null)
        assertThat(authService.introspect(login.token).permissions).containsExactlyInAnyOrder("goods:sku:read", "goods:sku:write")

        iamService.updateUserRoles("U-OP", UpdateUserRolesRequest(listOf("VIEWER")))

        val refreshed = authService.introspect(login.token)
        assertThat(refreshed.valid).isTrue()
        assertThat(refreshed.roles).containsExactly("VIEWER")
        assertThat(refreshed.permissions).containsExactly("goods:sku:read")
    }

    @Test
    fun `syncPermissions upserts new permissions, auto-grants OPERATOR and VIEWER without reverting manual revocations, and rejects cross-service conflicts`() {
        val opLogin = authService.login(LoginRequest("operator", "OpSecret123"), null, null)
        // Warm authz cache
        assertThat(authService.introspect(opLogin.token).permissions).doesNotContain("purchase:order:read")

        val first = iamService.syncPermissions(
            PermissionSyncRequest(
                serviceName = "waves-purchase",
                permissions = listOf(
                    PermissionSyncItemRequest("purchase:order:read", "查看采购单", "purchase", "采购单"),
                    PermissionSyncItemRequest("purchase:order:confirm", "确认采购单", "purchase", "采购单"),
                ),
            ),
        )
        assertThat(first.inserted).isEqualTo(2)
        assertThat(first.conflicted).isEmpty()

        // Cache was evicted so operator sees new permissions immediately
        assertThat(authService.introspect(opLogin.token).permissions)
            .contains("purchase:order:read", "purchase:order:confirm")

        val rolesAfterFirst = iamService.listRoles().associateBy { it.roleCode }
        assertThat(rolesAfterFirst.getValue("VIEWER").permissionCodes)
            .contains("purchase:order:read")
            .doesNotContain("purchase:order:confirm")

        // Admin manually revokes purchase:order:confirm from OPERATOR
        val opPermsWithoutConfirm = rolesAfterFirst.getValue("OPERATOR").permissionCodes.filter { it != "purchase:order:confirm" }
        iamService.updateRolePermissions("OPERATOR", UpdateRolePermissionsRequest(opPermsWithoutConfirm))

        // Second sync updates displayName and checks cross-service conflict -> does NOT re-grant revoked permission
        val second = iamService.syncPermissions(
            PermissionSyncRequest(
                serviceName = "waves-purchase",
                permissions = listOf(
                    PermissionSyncItemRequest("purchase:order:read", "查看采购单(新)", "purchase", "采购单"),
                    PermissionSyncItemRequest("purchase:order:confirm", "确认采购单", "purchase", "采购单"),
                ),
            ),
        )
        assertThat(second.inserted).isEqualTo(0)
        assertThat(second.updated).isEqualTo(1)
        assertThat(second.unchanged).isEqualTo(1)
        assertThat(iamService.listRoles().associateBy { it.roleCode }.getValue("OPERATOR").permissionCodes)
            .doesNotContain("purchase:order:confirm")

        // Conflict from another service does not overwrite sourceService
        val conflict = iamService.syncPermissions(
            PermissionSyncRequest(
                serviceName = "waves-other",
                permissions = listOf(
                    PermissionSyncItemRequest("purchase:order:read", "篡改名", "other", "其他"),
                ),
            ),
        )
        assertThat(conflict.conflicted).containsExactly("purchase:order:read")
        assertThat(permRepo.findByPermCode("purchase:order:read")?.sourceService).isEqualTo("waves-purchase")
    }
}
