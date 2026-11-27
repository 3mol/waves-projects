package cc.miaooo.waves.common.security

enum class PrincipalType {
    USER,
    INTERNAL_SERVICE,
}

data class AuthPrincipal(
    val type: PrincipalType,
    val userCode: String? = null,
    val username: String? = null,
    val displayName: String? = null,
    val roles: Set<String> = emptySet(),
    val permissions: Set<String> = emptySet(),
    val sessionId: String? = null,
    val serviceName: String? = null,
    val actAsUser: String? = null,
    val exp: Long = 0L,
) {
    fun isAdmin(): Boolean =
        type == PrincipalType.USER &&
            (AuthHeaders.ROLE_ADMIN in roles || AuthHeaders.WILDCARD_PERMISSION in permissions)

    fun isInternalService(): Boolean = type == PrincipalType.INTERNAL_SERVICE

    fun hasPermission(code: String): Boolean {
        if (isInternalService() || isAdmin()) return true
        return code in permissions
    }

    fun effectiveOperator(): String? = when (type) {
        PrincipalType.USER -> userCode ?: username
        PrincipalType.INTERNAL_SERVICE -> actAsUser ?: serviceName
    }
}
