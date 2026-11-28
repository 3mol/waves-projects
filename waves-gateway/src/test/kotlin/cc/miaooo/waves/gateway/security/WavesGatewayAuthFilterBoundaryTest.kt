package cc.miaooo.waves.gateway.security

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import reactor.core.publisher.Mono

/**
 * #73 网关鉴权边界单测：开关关闭放行、非 API 前缀放行、无效/过期会话 401、
 * 非法签名与类型冒充的内部凭证 401、透传头清洗的白名单（保留正常头）与
 * 错误响应的 JSON 边界。
 */
@Tag("gateway")
class WavesGatewayAuthFilterBoundaryTest {

    private val mapper = jacksonObjectMapper()
    private val secret = "gateway-boundary-secret-0123456789"

    private val validUser = AuthPrincipal(
        type = PrincipalType.USER,
        userCode = "U-OP",
        username = "operator",
        displayName = "操作员",
        roles = setOf("OPERATOR"),
        permissions = setOf("goods:sku:read"),
        sessionId = "sid-9",
    )

    private val properties = GatewayAuthProperties().apply {
        enabled = true
        internalSecret = secret
        contextTtlSeconds = 60L
    }

    private val resolver = object : SessionResolver {
        override fun resolve(rawToken: String): Mono<AuthPrincipal> =
            if (rawToken == "valid-token") Mono.just(validUser) else Mono.empty()
    }

    private val filter = WavesGatewayAuthFilter(properties, resolver, mapper)

    private fun chainThatCaptures(): Pair<GatewayFilterChain, () -> HttpHeaders?> {
        var headers: HttpHeaders? = null
        var called = false
        val chain = GatewayFilterChain { mutated ->
            called = true
            headers = mutated.request.headers
            Mono.empty()
        }
        return chain to { if (called) headers else null }
    }

    @Test
    @DisplayName("filter：enabled=false 时受保护路径无凭证也直接放行")
    fun shouldPassThroughWhenAuthDisabled() {
        properties.enabled = false
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/goods").build())
        val (chain, headers) = chainThatCaptures()

        filter.filter(exchange, chain).block()

        // headers() 非 null 说明 chain 被调用（放行）
        assertThat(headers()).isNotNull
        assertThat(exchange.response.statusCode).isNotEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    @DisplayName("filter：非 /api/ 前缀路径不经会话校验直接放行")
    fun shouldPassThroughNonApiPath() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/actuator/health").build())
        val (chain, headers) = chainThatCaptures()

        filter.filter(exchange, chain).block()

        assertThat(headers()).isNotNull
    }

    @Test
    @DisplayName("filter：无效/过期会话 token 返回 401 且不下传")
    fun shouldRejectExpiredSessionTokenWith401() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/goods")
                .header(HttpHeaders.AUTHORIZATION, "Bearer expired-token")
                .build(),
        )
        val (chain, headers) = chainThatCaptures()

        filter.filter(exchange, chain).block()

        assertThat(headers()).isNull()
        assertThat(exchange.response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
        assertThat(exchange.response.headers.contentType).isEqualTo(MediaType.APPLICATION_JSON)
    }

    @Test
    @DisplayName("filter：用错误密钥签名的内部凭证视为伪造返回 401")
    fun shouldRejectInternalTokenSignedWithWrongSecret() {
        val forgedToken = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-task"),
            "wrong-secret-not-the-configured-one",
        )
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/sku/single")
                .header(AuthHeaders.HEADER_INTERNAL_TOKEN, forgedToken)
                .build(),
        )
        val (chain, headers) = chainThatCaptures()

        filter.filter(exchange, chain).block()

        assertThat(headers()).isNull()
        assertThat(exchange.response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    @DisplayName("filter：正确签名但类型为 USER 的凭证冒充内部服务返回 401")
    fun shouldRejectUserTypedTokenOnInternalHeader() {
        val userTypedToken = WavesAuthTokenCodec.sign(validUser, secret)
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/sku/single")
                .header(AuthHeaders.HEADER_INTERNAL_TOKEN, userTypedToken)
                .build(),
        )
        val (chain, headers) = chainThatCaptures()

        filter.filter(exchange, chain).block()

        assertThat(headers()).isNull()
        assertThat(exchange.response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    @DisplayName("filter：清洗伪造的 x-user-* 头（含大小写变体）但保留正常业务头")
    fun shouldStripForgedUserHeadersButKeepLegitimateOnes() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/goods")
                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                .header("X-User-Code", "U-ADMIN")
                .header("x-user-roles", "ADMIN")
                .header("X-USER-PERMISSIONS", "*")
                .header("X-Request-Id", "req-123")
                .header("Accept-Language", "zh-CN")
                .build(),
        )
        val (chain, headers) = chainThatCaptures()

        filter.filter(exchange, chain).block()

        val downstream = headers()!!
        assertThat(downstream["X-User-Code"]).isNullOrEmpty()
        assertThat(downstream["x-user-roles"]).isNullOrEmpty()
        assertThat(downstream["X-USER-PERMISSIONS"]).isNullOrEmpty()
        // 正常业务头与鉴权上下文不受清洗影响
        assertThat(downstream.getFirst("X-Request-Id")).isEqualTo("req-123")
        assertThat(downstream.getFirst("Accept-Language")).isEqualTo("zh-CN")
        val signedContext = downstream.getFirst(AuthHeaders.HEADER_AUTH_CONTEXT)
        assertThat(signedContext).isNotBlank
        assertThat(WavesAuthTokenCodec.verify(signedContext!!, secret)?.userCode).isEqualTo("U-OP")
    }

    @Test
    @DisplayName("filter：Bearer 值为空白时按无凭证处理返回 401（不回退 cookie）")
    fun shouldTreatBlankBearerAsMissingCredential() {
        val blankBearer = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/goods")
                .header(HttpHeaders.AUTHORIZATION, "Bearer ")
                .build(),
        )
        val (chain1, headers1) = chainThatCaptures()
        filter.filter(blankBearer, chain1).block()
        assertThat(headers1()).isNull()
        assertThat(blankBearer.response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    @DisplayName("filter：Authorization 非 Bearer 格式（如 Basic）时回退 cookie 提取")
    fun shouldFallBackToCookieWhenAuthorizationNotBearer() {
        val cookieFallback = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/goods")
                .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz")
                .cookie(org.springframework.http.HttpCookie(AuthHeaders.COOKIE_SESSION, "valid-token"))
                .build(),
        )
        val (chain2, headers2) = chainThatCaptures()
        filter.filter(cookieFallback, chain2).block()

        assertThat(headers2()).isNotNull
        assertThat(cookieFallback.response.statusCode).isNotEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    @DisplayName("filter：白名单路径 /actuator/** 通配放行且不要求凭证")
    fun shouldWhitelistActuatorWildcardPaths() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/actuator/prometheus").build())
        val (chain, headers) = chainThatCaptures()

        filter.filter(exchange, chain).block()

        assertThat(headers()).isNotNull
    }
}
