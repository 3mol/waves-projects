package cc.miaooo.waves.auth.service

import cc.miaooo.waves.auth.dto.AuthUserDto
import cc.miaooo.waves.auth.dto.ChangePasswordRequest
import cc.miaooo.waves.auth.dto.IntrospectResponse
import cc.miaooo.waves.auth.dto.LoginRequest
import cc.miaooo.waves.auth.dto.LoginResponse
import cc.miaooo.waves.auth.dto.UserAuthzResponse
import cc.miaooo.waves.auth.entity.SysUser
import cc.miaooo.waves.auth.enum.PermissionStatus
import cc.miaooo.waves.auth.enum.RoleStatus
import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.repository.PermissionRepository
import cc.miaooo.waves.auth.repository.RolePermissionRepository
import cc.miaooo.waves.auth.repository.RoleRepository
import cc.miaooo.waves.auth.repository.UserRepository
import cc.miaooo.waves.auth.repository.UserRoleRepository
import cc.miaooo.waves.auth.session.AuthSessionProperties
import cc.miaooo.waves.auth.session.SessionRecord
import cc.miaooo.waves.auth.session.SessionStore
import cc.miaooo.waves.auth.session.UserAuthzSnapshot
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import cc.miaooo.waves.common.security.WavesUnauthorizedException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.Clock
import java.time.LocalDateTime
import java.util.Base64
import java.util.UUID

@Service
class AuthService(
    private val userRepository: UserRepository,
    private val roleRepository: RoleRepository,
    private val permissionRepository: PermissionRepository,
    private val userRoleRepository: UserRoleRepository,
    private val rolePermissionRepository: RolePermissionRepository,
    private val sessionStore: SessionStore,
    private val passwordEncoder: PasswordEncoder,
    private val sessionProperties: AuthSessionProperties,
    private val authProperties: WavesAuthProperties,
    private val clock: Clock = Clock.systemUTC(),
) {

    private val secureRandom = SecureRandom()
    private val tokenEncoder = Base64.getUrlEncoder().withoutPadding()

    @Transactional
    fun login(request: LoginRequest, ip: String?, userAgent: String?): LoginResponse {
        val username = request.username.trim()
        if (sessionStore.isLoginLocked(username)) {
            throw BusinessException(BusinessException.AUTH_ACCOUNT_LOCKED, "连续密码错误次数过多，账号已临时锁定")
        }
        val user = userRepository.findByUsername(username)
        if (user == null || !passwordEncoder.matches(request.password, user.passwordHash)) {
            sessionStore.recordLoginFailure(username)
            throw BusinessException(BusinessException.AUTH_INVALID_CREDENTIALS, "用户名或密码错误")
        }
        if (user.status != UserStatus.ACTIVE) {
            throw BusinessException(BusinessException.AUTH_ACCOUNT_DISABLED, "账号已被禁用")
        }

        sessionStore.clearLoginFailure(username)

        val rawToken = generateOpaqueToken()
        val tokenHash = WavesAuthTokenCodec.sha256Hex(rawToken)
        val nowMillis = clock.millis()
        val sessionId = UUID.randomUUID().toString()
        val maxExpireAt = nowMillis + sessionProperties.maxLifetimeSeconds * 1_000L

        val record = SessionRecord(
            sessionId = sessionId,
            userCode = user.userCode,
            username = user.username,
            displayName = user.displayName,
            loginAt = nowMillis,
            lastActiveAt = nowMillis,
            maxExpireAt = maxExpireAt,
            ip = ip,
            userAgent = userAgent,
        )
        sessionStore.createSession(tokenHash, record)

        val snapshot = buildUserAuthzSnapshot(user)
        sessionStore.saveUserAuthz(snapshot)

        user.lastLoginAt = LocalDateTime.ofInstant(clock.instant(), java.time.ZoneId.systemDefault())
        userRepository.save(user)

        return LoginResponse(
            token = rawToken,
            expiresIn = sessionProperties.ttlSeconds,
            user = AuthUserDto(
                userCode = user.userCode,
                username = user.username,
                displayName = user.displayName,
                roles = snapshot.roles.sorted(),
                permissions = snapshot.permissions.sorted(),
            ),
        )
    }

    fun logout(rawToken: String?) {
        if (!rawToken.isNullOrBlank()) {
            sessionStore.deleteSession(WavesAuthTokenCodec.sha256Hex(rawToken))
        }
    }

    @Transactional(readOnly = true)
    fun me(principal: AuthPrincipal): AuthUserDto {
        val userCode = principal.userCode ?: throw WavesUnauthorizedException()
        val user = userRepository.findByUserCode(userCode) ?: throw WavesUnauthorizedException()
        if (user.status != UserStatus.ACTIVE) {
            throw WavesUnauthorizedException("账号已被禁用")
        }
        val snapshot = buildUserAuthzSnapshot(user)
        sessionStore.saveUserAuthz(snapshot)
        return AuthUserDto(
            userCode = user.userCode,
            username = user.username,
            displayName = user.displayName,
            roles = snapshot.roles.sorted(),
            permissions = snapshot.permissions.sorted(),
        )
    }

    @Transactional
    fun changePassword(principal: AuthPrincipal, request: ChangePasswordRequest) {
        val userCode = principal.userCode ?: throw WavesUnauthorizedException()
        val user = userRepository.findByUserCode(userCode) ?: throw WavesUnauthorizedException()
        if (!passwordEncoder.matches(request.oldPassword, user.passwordHash)) {
            throw BusinessException(BusinessException.AUTH_OLD_PASSWORD_INCORRECT, "原密码不正确")
        }
        user.passwordHash = passwordEncoder.encode(request.newPassword)
        userRepository.save(user)
        sessionStore.kickAllSessions(user.userCode)
    }

    @Transactional(readOnly = true)
    fun introspect(rawToken: String): IntrospectResponse {
        if (rawToken.isBlank()) return IntrospectResponse(valid = false)
        val tokenHash = WavesAuthTokenCodec.sha256Hex(rawToken)
        val record = sessionStore.findSession(tokenHash) ?: return IntrospectResponse(valid = false)
        val nowMillis = clock.millis()
        if (nowMillis >= record.maxExpireAt) {
            sessionStore.deleteSession(tokenHash)
            return IntrospectResponse(valid = false)
        }
        val authz = sessionStore.getUserAuthz(record.userCode) ?: loadAndCacheUserAuthz(record.userCode)
        if (authz == null || authz.status != UserStatus.ACTIVE) {
            return IntrospectResponse(valid = false)
        }
        if (nowMillis - record.lastActiveAt > sessionProperties.slidingRenewThresholdSeconds * 1_000L) {
            sessionStore.touchSession(tokenHash, record.copy(lastActiveAt = nowMillis))
        }
        return IntrospectResponse(
            valid = true,
            userCode = record.userCode,
            username = record.username,
            displayName = record.displayName,
            roles = authz.roles,
            permissions = authz.permissions,
            sessionId = record.sessionId,
            exp = (nowMillis / 1_000L) + authProperties.contextTtlSeconds,
        )
    }

    @Transactional(readOnly = true)
    fun getUserAuthz(userCode: String): UserAuthzResponse? {
        val snapshot = loadAndCacheUserAuthz(userCode) ?: return null
        return UserAuthzResponse(
            userCode = snapshot.userCode,
            status = snapshot.status,
            roles = snapshot.roles,
            permissions = snapshot.permissions,
        )
    }

    fun loadAndCacheUserAuthz(userCode: String): UserAuthzSnapshot? {
        val user = userRepository.findByUserCode(userCode) ?: return null
        val snapshot = buildUserAuthzSnapshot(user)
        sessionStore.saveUserAuthz(snapshot)
        return snapshot
    }

    private fun buildUserAuthzSnapshot(user: SysUser): UserAuthzSnapshot {
        val userId = user.id ?: return UserAuthzSnapshot(user.userCode, user.status, emptySet(), emptySet())
        val roleLinks = userRoleRepository.findByUserId(userId)
        val roleIds = roleLinks.map { it.roleId }
        val activeRoles = roleRepository.findAllByIds(roleIds).filter { it.status == RoleStatus.ACTIVE }
        val roleCodes = activeRoles.map { it.roleCode }.toSet()

        val permissions = if (AuthHeaders.ROLE_ADMIN in roleCodes) {
            setOf(AuthHeaders.WILDCARD_PERMISSION)
        } else {
            val activeRoleIds = activeRoles.mapNotNull { it.id }
            val permIds = rolePermissionRepository.findByRoleIds(activeRoleIds).map { it.permissionId }.distinct()
            permissionRepository.findAllByIds(permIds)
                .filter { it.status == PermissionStatus.ACTIVE }
                .map { it.permCode }
                .toSet()
        }
        return UserAuthzSnapshot(
            userCode = user.userCode,
            status = user.status,
            roles = roleCodes,
            permissions = permissions,
        )
    }

    private fun generateOpaqueToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return tokenEncoder.encodeToString(bytes)
    }
}
