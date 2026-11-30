package cc.miaooo.waves.test.integration

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.test.common.AuthUserResultDto
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestAuth
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.assertErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import java.time.Duration

/**
 * 全栈经网关的 RBAC 认证、权限自动上报、角色实时改权与踢下线 E2E 回归。
 */
@Tag("smoke")
@Tag("integration")
class AuthRbacE2ETest {

    private val gatewayUrl = ServiceUrls.GATEWAY
    private val anonGateway = TestClient(gatewayUrl)
    private val adminGateway = TestClient.forService(gatewayUrl)

    @Test
    fun `unauthenticated request returns 401 and invalid login returns 8001`() {
        val res = anonGateway.raw(HttpMethod.GET, "/api/goods")
        assertThat(res.statusCode).isEqualTo(401)

        assertErrorCode(BusinessException.AUTH_INVALID_CREDENTIALS) {
            anonGateway.post<Map<String, Any>>(
                "/api/auth/login",
                mapOf("username" to "admin", "password" to "WrongPass@123"),
            )
        }
    }

    @Test
    fun `auto-reported permission tree contains all 9 business domains and iam domain`() {
        var domains = emptyMap<String, List<String>>()
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(500)).untilAsserted {
            val tree = adminGateway.getList<Map<String, Any>>("/api/iam/permissions")
            domains = tree.associate { node ->
                val domain = node["domain"] as String
                @Suppress("UNCHECKED_CAST")
                val groups = node["groups"] as List<Map<String, Any>>
                val codes = groups.flatMap { g ->
                    @Suppress("UNCHECKED_CAST")
                    (g["permissions"] as List<Map<String, Any>>).map { it["code"] as String }
                }
                domain to codes
            }
            assertThat(domains.keys).contains(
                "iam",
                "goods",
                "inventory",
                "purchase",
                "order",
                "logistics",
                "transfer",
                "settlement",
                "task",
            )
        }

        assertThat(domains.getValue("purchase")).contains("purchase:order:confirm")
        assertThat(domains.getValue("goods")).contains("goods:sku:write", "goods:category:write")
        assertThat(domains.getValue("inventory")).contains("inventory:stock:adjust")
        assertThat(domains.getValue("task")).contains("task:job:read", "task:import:create")
    }

    @Test
    fun `built-in VIEWER and OPERATOR roles enforce RBAC across gateway`() {
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(500)).untilAsserted {
            val tree = adminGateway.getList<Map<String, Any>>("/api/iam/permissions")
            val domains = tree.map { it["domain"] as String }.toSet()
            assertThat(domains).contains("goods", "inventory", "purchase")
        }

        val viewerToken = TestAuth.loginBearer("viewer", "Viewer@123456", gatewayUrl)
        val viewer = TestClient.withBearer(gatewayUrl, viewerToken)

        assertThat(viewer.raw(HttpMethod.GET, "/api/goods").statusCode).isEqualTo(200)
        assertThat(viewer.raw(HttpMethod.GET, "/api/warehouse").statusCode).isEqualTo(200)
        assertThat(viewer.raw(HttpMethod.GET, "/api/purchase-order").statusCode).isEqualTo(200)

        assertThat(
            viewer.raw(HttpMethod.POST, "/api/category", mapOf("code" to "CAT-V-DENY", "name" to "Deny")).statusCode,
        ).isEqualTo(403)
        assertThat(
            viewer.raw(
                HttpMethod.POST,
                "/api/warehouse",
                mapOf("code" to "WH-V-DENY", "name" to "Deny", "address" to "NA", "type" to "SELF_OWNED"),
            ).statusCode,
        ).isEqualTo(403)

        val opToken = TestAuth.loginBearer("operator", "Operator@123456", gatewayUrl)
        val operator = TestClient.withBearer(gatewayUrl, opToken)
        val suffix = System.currentTimeMillis().toString(36)

        val createdCat = operator.post<Map<String, Any>>(
            "/api/category",
            mapOf("code" to "CAT-OP-$suffix", "name" to "操作员类目-$suffix"),
        )
        assertThat(createdCat["code"]).isEqualTo("CAT-OP-$suffix")

        assertThat(operator.raw(HttpMethod.GET, "/api/iam/users").statusCode).isEqualTo(403)
    }

    @Test
    fun `role permission updates take effect immediately without relogin and session kick invalidates token`() {
        val suffix = System.currentTimeMillis().toString(36)
        val roleCode = "R_E2E_${suffix.uppercase()}"
        val username = "e2e_user_$suffix"

        adminGateway.post<Map<String, Any>>(
            "/api/iam/roles",
            mapOf(
                "roleCode" to roleCode,
                "roleName" to "测试角色-$suffix",
                "description" to "E2E 动态改权验证",
                "permissionCodes" to listOf("goods:category:read"),
            ),
        )
        val createdUser = adminGateway.post<Map<String, Any>>(
            "/api/iam/users",
            mapOf(
                "username" to username,
                "displayName" to "E2E 用户",
                "password" to "Pass@123456",
                "roleCodes" to listOf(roleCode),
            ),
        )
        val userCode = createdUser["userCode"] as String

        val userToken = TestAuth.loginBearer(username, "Pass@123456", gatewayUrl)
        val userClient = TestClient.withBearer(gatewayUrl, userToken)

        assertThat(userClient.raw(HttpMethod.GET, "/api/category").statusCode).isEqualTo(200)
        assertThat(
            userClient.raw(HttpMethod.POST, "/api/category", mapOf("code" to "CAT-R1-$suffix", "name" to "Deny")).statusCode,
        ).isEqualTo(403)

        // 实时增权：无需重新登录立即拥有 goods:category:write
        adminGateway.put<Map<String, Any>>(
            "/api/iam/roles/$roleCode/permissions",
            mapOf("permissionCodes" to listOf("goods:category:read", "goods:category:write")),
        )
        val writeRes = userClient.raw(
            HttpMethod.POST,
            "/api/category",
            mapOf("code" to "CAT-R2-$suffix", "name" to "Allow-$suffix"),
        )
        assertThat(writeRes.statusCode).isEqualTo(200)

        // 实时减权：无需重新登录立即被拦截 403
        adminGateway.put<Map<String, Any>>(
            "/api/iam/roles/$roleCode/permissions",
            mapOf("permissionCodes" to listOf("goods:category:read")),
        )
        assertThat(
            userClient.raw(HttpMethod.POST, "/api/category", mapOf("code" to "CAT-R3-$suffix", "name" to "Deny2")).statusCode,
        ).isEqualTo(403)

        // /me 正常返回
        assertThat(userClient.get<AuthUserResultDto>("/api/auth/me").username).isEqualTo(username)

        // 管理员踢下线 → 原 token 立即 401
        adminGateway.delete<Unit>("/api/iam/users/$userCode/sessions")
        assertThat(userClient.raw(HttpMethod.GET, "/api/auth/me").statusCode).isEqualTo(401)
    }
}
