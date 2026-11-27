package cc.miaooo.waves.common.security

class WavesUnauthorizedException(message: String = "未登录或会话已失效") : RuntimeException(message)

class WavesAccessDeniedException(message: String = "无权执行此操作") : RuntimeException(message)

object AuthContextHolder {

    private val principalHolder = ThreadLocal<AuthPrincipal?>()
    private val rawHeaderHolder = ThreadLocal<String?>()

    fun set(principal: AuthPrincipal, rawHeader: String? = null) {
        principalHolder.set(principal)
        rawHeaderHolder.set(rawHeader)
    }

    fun get(): AuthPrincipal? = principalHolder.get()

    fun getRawHeader(): String? = rawHeaderHolder.get()

    fun requireUser(): AuthPrincipal {
        val principal = principalHolder.get()
        if (principal == null || principal.type != PrincipalType.USER) {
            throw WavesUnauthorizedException()
        }
        return principal
    }

    fun currentUserCode(): String? = principalHolder.get()?.effectiveOperator()

    fun clear() {
        principalHolder.remove()
        rawHeaderHolder.remove()
    }
}
