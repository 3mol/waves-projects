package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestAuth
import cc.miaooo.waves.test.common.TestClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod

/**
 * 可观测性与事件可靠性全栈 E2E 回归：
 * 1. 验证网关对 200 与 401 响应均返回 32 位十六进制 `X-Trace-Id` 响应头；
 * 2. 验证外部传入 W3C `traceparent` 时 `X-Trace-Id` 原样串联继承其 `traceId`；
 * 3. 验证 `/api/ops/waves-*`（Outbox / DLT 运维接口）在 Compose DB 栈下强制要求 `ADMIN` 角色。
 */
@Tag("smoke")
@Tag("integration")
class ObservabilityEventReliabilityE2ETest {

    private val gatewayUrl = ServiceUrls.GATEWAY
    private val anonGateway = TestClient(gatewayUrl)
    private val adminGateway = TestClient.forService(gatewayUrl)

    @Test
    fun `gateway returns 32-hex X-Trace-Id on both 200 and 401 responses`() {
        val unauthRes = anonGateway.raw(HttpMethod.GET, "/api/goods")
        assertThat(unauthRes.statusCode).isEqualTo(401)
        val unauthTraceId = unauthRes.firstHeader("X-Trace-Id")
        assertThat(unauthTraceId).matches("^[0-9a-f]{32}$")

        val okRes = adminGateway.raw(HttpMethod.GET, "/api/sku")
        assertThat(okRes.statusCode).isEqualTo(200)
        val okTraceId = okRes.firstHeader("X-Trace-Id")
        assertThat(okTraceId).matches("^[0-9a-f]{32}$")
    }

    @Test
    fun `gateway preserves incoming W3C traceparent traceId in X-Trace-Id response header`() {
        val incomingTraceId = "4bf92f3577b34da6a3ce929d0e0e4736"
        val incomingSpanId = "00f067aa0ba902b7"
        val res = adminGateway.raw(
            method = HttpMethod.GET,
            path = "/api/sku",
            extraHeaders = mapOf("traceparent" to "00-$incomingTraceId-$incomingSpanId-01"),
        )
        assertThat(res.statusCode).isEqualTo(200)
        assertThat(res.firstHeader("X-Trace-Id")).isEqualTo(incomingTraceId)
    }

    @Test
    fun `event ops outbox and dlt endpoints enforce ADMIN-only RBAC across gateway`() {
        assertThat(anonGateway.raw(HttpMethod.GET, "/api/ops/waves-trade/outbox").statusCode)
            .isEqualTo(401)

        val operatorToken = TestAuth.loginBearer("operator", "Operator@123456", gatewayUrl)
        val operatorGateway = TestClient.withBearer(gatewayUrl, operatorToken)
        assertThat(operatorGateway.raw(HttpMethod.GET, "/api/ops/waves-trade/outbox").statusCode)
            .isEqualTo(403)
        assertThat(operatorGateway.raw(HttpMethod.GET, "/api/ops/waves-supply-chain/dlt").statusCode)
            .isEqualTo(403)
        assertThat(operatorGateway.raw(HttpMethod.GET, "/api/ops/waves-stats/dlt").statusCode)
            .isEqualTo(403)

        val opsReadPaths = listOf(
            "/api/ops/waves-base/outbox?page=0&size=5",
            "/api/ops/waves-trade/outbox?page=0&size=5",
            "/api/ops/waves-trade/dlt?page=0&size=5",
            "/api/ops/waves-supply-chain/outbox?page=0&size=5",
            "/api/ops/waves-supply-chain/dlt?page=0&size=5",
            "/api/ops/waves-connector/outbox?page=0&size=5",
            "/api/ops/waves-connector/dlt?page=0&size=5",
            "/api/ops/waves-stats/dlt?page=0&size=5",
        )
        for (path in opsReadPaths) {
            val page = adminGateway.getPage<Map<String, Any>>(path)
            assertThat(page.content).isNotNull()
        }
    }

    @Test
    fun `ops events catalog enforces ADMIN-only RBAC and discovers enabled services with topics`() {
        assertThat(anonGateway.raw(HttpMethod.GET, "/api/ops/events/catalog").statusCode)
            .isEqualTo(401)

        val operatorToken = TestAuth.loginBearer("operator", "Operator@123456", gatewayUrl)
        val operatorGateway = TestClient.withBearer(gatewayUrl, operatorToken)
        assertThat(operatorGateway.raw(HttpMethod.GET, "/api/ops/events/catalog").statusCode)
            .isEqualTo(403)

        val catalog = adminGateway.get<Map<String, List<Map<String, Any>>>>("/api/ops/events/catalog")
        val dltServices = catalog["dltServices"].orEmpty()
        val outboxServices = catalog["outboxServices"].orEmpty()

        assertThat(dltServices.map { it["code"] }).contains(
            "waves-trade",
            "waves-supply-chain",
            "waves-connector",
            "waves-stats",
        )
        assertThat(outboxServices.map { it["code"] }).contains(
            "waves-base",
            "waves-trade",
            "waves-supply-chain",
            "waves-connector",
        )
        (dltServices + outboxServices).forEach { entry ->
            assertThat(entry["label"] as? String).isNotBlank()
            @Suppress("UNCHECKED_CAST")
            assertThat(entry["topics"] as? List<String>).isNotEmpty()
        }
    }
}
