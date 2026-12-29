package cc.miaooo.waves.gateway.security

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.http.HttpCookie
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import reactor.core.publisher.Mono

class WavesGatewayAuthFilterTest {

    private val mapper = jacksonObjectMapper()
    private val secret = "gateway-test-secret-0123456789abcdef"

    private val properties = GatewayAuthProperties().apply {
        enabled = true
        internalSecret = secret
        contextTtlSeconds = 60L
    }

    private val validUser = AuthPrincipal(
        type = PrincipalType.USER,
        userCode = "U-ADMIN",
        username = "admin",
        displayName = "系统管理员",
        roles = setOf("ADMIN"),
        permissions = setOf("*"),
        sessionId = "sid-1",
    )

    private val stubResolver = object : SessionResolver {
        override fun resolve(rawToken: String): Mono<AuthPrincipal> =
            if (rawToken == "valid-token") Mono.just(validUser) else Mono.empty()
    }

    private val filter = WavesGatewayAuthFilter(properties, stubResolver, mapper)

    @Test
    fun `strips forged headers even on whitelisted paths`() {
        val req = MockServerHttpRequest.post("/api/auth/login")
            .header(AuthHeaders.HEADER_AUTH_CONTEXT, "forged-ctx")
            .header("X-User-Code", "U-ADMIN")
            .build()
        val exchange = MockServerWebExchange.from(req)
        var capturedHeaders: HttpHeaders? = null

        filter.filter(exchange, GatewayFilterChain { mutated ->
            capturedHeaders = mutated.request.headers
            Mono.empty()
        }).block()

        assertThat(capturedHeaders).isNotNull
        assertThat(capturedHeaders!!.containsKey(AuthHeaders.HEADER_AUTH_CONTEXT)).isFalse()
        assertThat(capturedHeaders!!.containsKey("X-User-Code")).isFalse()
    }

    @Test
    fun `blocks external access to internal paths with 403`() {
        for (path in listOf("/api/auth/internal/introspect", "/api/iam/internal/permissions/sync")) {
            val exchange = MockServerWebExchange.from(MockServerHttpRequest.post(path).build())
            var nextCalled = false

            filter.filter(exchange, GatewayFilterChain {
                nextCalled = true
                Mono.empty()
            }).block()

            assertThat(nextCalled).isFalse()
            assertThat(exchange.response.statusCode).isEqualTo(HttpStatus.FORBIDDEN)
        }
    }

    @Test
    fun `rejects unauthenticated protected request with 401`() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/goods").build())
        var nextCalled = false

        filter.filter(exchange, GatewayFilterChain {
            nextCalled = true
            Mono.empty()
        }).block()

        assertThat(nextCalled).isFalse()
        assertThat(exchange.response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }

    @Test
    fun `cookie write request requires X-Requested-With WavesUI header`() {
        val missingHeaderExchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/goods")
                .cookie(HttpCookie(AuthHeaders.COOKIE_SESSION, "valid-token"))
                .build(),
        )
        filter.filter(missingHeaderExchange, GatewayFilterChain { Mono.empty() }).block()
        assertThat(missingHeaderExchange.response.statusCode).isEqualTo(HttpStatus.FORBIDDEN)

        val okExchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/goods")
                .cookie(HttpCookie(AuthHeaders.COOKIE_SESSION, "valid-token"))
                .header(AuthHeaders.HEADER_REQUESTED_WITH, AuthHeaders.REQUESTED_WITH_UI_VALUE)
                .build(),
        )
        var downstreamContext: String? = null
        filter.filter(okExchange, GatewayFilterChain { mutated ->
            downstreamContext = mutated.request.headers.getFirst(AuthHeaders.HEADER_AUTH_CONTEXT)
            Mono.empty()
        }).block()

        assertThat(downstreamContext).isNotBlank()
        val verified = WavesAuthTokenCodec.verify(downstreamContext!!, secret)
        assertThat(verified?.userCode).isEqualTo("U-ADMIN")
    }

    @Test
    fun `allows anonymous GET and HEAD on public asset paths while preserving forwarded host`() {
        for (req in listOf(
            MockServerHttpRequest.get("/api/base/assets/public/AST-123")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, "forged")
                .header("X-Forwarded-Proto", "http")
                .header("X-Forwarded-Host", "work-pc:30080")
                .build(),
            MockServerHttpRequest.head("/api/base/assets/public/AST-123")
                .header("X-Forwarded-Proto", "http")
                .header("X-Forwarded-Host", "192.168.1.50:30080")
                .build(),
        )) {
            val exchange = MockServerWebExchange.from(req)
            var captured: HttpHeaders? = null
            filter.filter(exchange, GatewayFilterChain { mutated ->
                captured = mutated.request.headers
                Mono.empty()
            }).block()

            assertThat(captured).isNotNull
            assertThat(captured!!.containsKey(AuthHeaders.HEADER_AUTH_CONTEXT)).isFalse()
            assertThat(captured!!.getFirst("X-Forwarded-Proto")).isEqualTo("http")
            assertThat(captured!!.getFirst("X-Forwarded-Host")).isIn("work-pc:30080", "192.168.1.50:30080")
        }
    }

    @Test
    fun `rejects anonymous write methods on publicReadOnlyPaths with 401`() {
        for (req in listOf(
            MockServerHttpRequest.post("/api/base/assets/public/AST-123").build(),
            MockServerHttpRequest.delete("/api/base/assets/public/AST-123").build(),
        )) {
            val exchange = MockServerWebExchange.from(req)
            var nextCalled = false
            filter.filter(exchange, GatewayFilterChain {
                nextCalled = true
                Mono.empty()
            }).block()

            assertThat(nextCalled).isFalse()
            assertThat(exchange.response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
        }
    }

    @Test
    fun `cookie GET download request passes without X-Requested-With header`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/task/T-1/result")
                .cookie(HttpCookie(AuthHeaders.COOKIE_SESSION, "valid-token"))
                .build(),
        )
        var downstreamContext: String? = null
        filter.filter(exchange, GatewayFilterChain { mutated ->
            downstreamContext = mutated.request.headers.getFirst(AuthHeaders.HEADER_AUTH_CONTEXT)
            Mono.empty()
        }).block()

        assertThat(downstreamContext).isNotBlank()
        assertThat(WavesAuthTokenCodec.verify(downstreamContext!!, secret)?.username).isEqualTo("admin")
    }

    @Test
    fun `bearer write request passes without X-Requested-With header`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/goods")
                .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token")
                .build(),
        )
        var downstreamContext: String? = null
        filter.filter(exchange, GatewayFilterChain { mutated ->
            downstreamContext = mutated.request.headers.getFirst(AuthHeaders.HEADER_AUTH_CONTEXT)
            Mono.empty()
        }).block()

        assertThat(downstreamContext).isNotBlank()
        assertThat(WavesAuthTokenCodec.verify(downstreamContext!!, secret)?.userCode).isEqualTo("U-ADMIN")
    }

    @Test
    fun `accepts valid internal service token and rejects forged internal token`() {
        val validToken = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-task", actAsUser = "U-OP"),
            secret,
        )
        val okExchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/sku/single")
                .header(AuthHeaders.HEADER_INTERNAL_TOKEN, validToken)
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, "forged")
                .build(),
        )
        var forwardedHeaders: HttpHeaders? = null
        filter.filter(okExchange, GatewayFilterChain { mutated ->
            forwardedHeaders = mutated.request.headers
            Mono.empty()
        }).block()

        assertThat(forwardedHeaders?.getFirst(AuthHeaders.HEADER_INTERNAL_TOKEN)).isEqualTo(validToken)
        assertThat(forwardedHeaders?.containsKey(AuthHeaders.HEADER_AUTH_CONTEXT)).isFalse()

        val forgedExchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/sku/single")
                .header(AuthHeaders.HEADER_INTERNAL_TOKEN, "forged.internal.token")
                .build(),
        )
        filter.filter(forgedExchange, GatewayFilterChain { Mono.empty() }).block()
        assertThat(forgedExchange.response.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)
    }
}
