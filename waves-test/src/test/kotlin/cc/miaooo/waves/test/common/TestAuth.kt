package cc.miaooo.waves.test.common

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import org.springframework.http.HttpHeaders
import java.util.concurrent.ConcurrentHashMap

data class LoginResultDto(
    val token: String,
    val expiresIn: Long,
    val user: AuthUserResultDto,
)

data class AuthUserResultDto(
    val userCode: String,
    val username: String,
    val displayName: String,
    val roles: List<String>,
    val permissions: List<String>,
)

/**
 * E2E 测试认证工具：
 * - 经网关访问时自动使用 admin 账号登录并缓存 Bearer Token；
 * - 直连单个业务服务端口时，使用共享密钥签发 `X-Waves-Auth-Context` 头。
 */
object TestAuth {

    val AUTH_ENABLED: Boolean
        get() = !System.getProperty("test.auth.enabled", "true").equals("false", ignoreCase = true)

    val INTERNAL_SECRET: String
        get() = System.getProperty(
            "waves.auth.internal.secret",
            System.getenv("WAVES_AUTH_INTERNAL_SECRET") ?: "waves-dev-internal-secret-change-in-prod-32bytes",
        )

    val ADMIN_USERNAME: String
        get() = System.getProperty("test.auth.username", "admin")

    val ADMIN_PASSWORD: String
        get() = System.getProperty("test.auth.password", "Admin@123456")

    private val bearerCache = ConcurrentHashMap<String, String>()

    fun login(
        username: String,
        password: String,
        gatewayUrl: String = ServiceUrls.GATEWAY,
    ): LoginResultDto =
        TestClient(gatewayUrl.trimEnd('/')).post(
            "/api/auth/login",
            mapOf("username" to username, "password" to password),
        )

    fun loginBearer(
        username: String,
        password: String,
        gatewayUrl: String = ServiceUrls.GATEWAY,
    ): String = login(username, password, gatewayUrl).token

    fun headersFor(baseUrl: String): Map<String, String> {
        if (!AUTH_ENABLED) return emptyMap()
        val normalized = baseUrl.trimEnd('/')
        return if (normalized == ServiceUrls.GATEWAY || ServiceUrls.USE_GATEWAY) {
            val token = bearerCache.computeIfAbsent(normalized) { gw ->
                loginBearer(ADMIN_USERNAME, ADMIN_PASSWORD, gw)
            }
            mapOf(HttpHeaders.AUTHORIZATION to "Bearer $token")
        } else {
            val signed = WavesAuthTokenCodec.sign(
                AuthPrincipal(
                    type = PrincipalType.USER,
                    userCode = "U-ADMIN",
                    username = ADMIN_USERNAME,
                    displayName = "系统管理员",
                    roles = setOf(AuthHeaders.ROLE_ADMIN),
                    permissions = setOf(AuthHeaders.WILDCARD_PERMISSION),
                    sessionId = "waves-test-direct",
                ),
                INTERNAL_SECRET,
            )
            mapOf(AuthHeaders.HEADER_AUTH_CONTEXT to signed)
        }
    }
}
