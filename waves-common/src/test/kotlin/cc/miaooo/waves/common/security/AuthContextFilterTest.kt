package cc.miaooo.waves.common.security

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import jakarta.servlet.FilterChain
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class AuthContextFilterTest {

    private val mapper = jacksonObjectMapper()
    private val secret = "test-secret-0123456789abcdef0123456789"

    @AfterEach
    fun cleanup() {
        AuthContextHolder.clear()
    }

    @Test
    fun `allows unauthenticated non-internal path when enforce is false`() {
        val filter = AuthContextFilter(WavesAuthProperties().apply { enforce = false; internalSecret = secret }, mapper)
        val req = MockHttpServletRequest("GET", "/api/goods")
        val res = MockHttpServletResponse()
        var called = false

        filter.doFilter(req, res, FilterChain { _, _ ->
            called = true
            assertThat(AuthContextHolder.get()).isNull()
        })

        assertThat(called).isTrue()
        assertThat(res.status).isEqualTo(200)
    }

    @Test
    fun `returns 401 when enforce is true and headers are absent on protected path`() {
        val filter = AuthContextFilter(WavesAuthProperties().apply { enforce = true; internalSecret = secret }, mapper)
        val req = MockHttpServletRequest("GET", "/api/auth/me")
        val res = MockHttpServletResponse()
        var called = false

        filter.doFilter(req, res, FilterChain { _, _ -> called = true })

        assertThat(called).isFalse()
        assertThat(res.status).isEqualTo(401)
        assertThat(mapper.readTree(res.contentAsString).path("code").asInt()).isEqualTo(401)
    }

    @Test
    fun `rejects tampered or expired context header even when enforce is false`() {
        val filter = AuthContextFilter(WavesAuthProperties().apply { enforce = false; internalSecret = secret }, mapper)
        val req = MockHttpServletRequest("GET", "/api/goods")
        req.addHeader(AuthHeaders.HEADER_AUTH_CONTEXT, "tampered.signature")
        val res = MockHttpServletResponse()
        var called = false

        filter.doFilter(req, res, FilterChain { _, _ -> called = true })

        assertThat(called).isFalse()
        assertThat(res.status).isEqualTo(401)
    }

    @Test
    fun `populates AuthContextHolder for valid context header and clears in finally`() {
        val filter = AuthContextFilter(WavesAuthProperties().apply { enforce = true; internalSecret = secret }, mapper)
        val principal = AuthPrincipal(
            type = PrincipalType.USER,
            userCode = "U-ADMIN",
            username = "admin",
            roles = setOf("ADMIN"),
            permissions = setOf("*"),
            sessionId = "s-1",
        )
        val header = WavesAuthTokenCodec.sign(principal, secret)
        val req = MockHttpServletRequest("GET", "/api/auth/me")
        req.addHeader(AuthHeaders.HEADER_AUTH_CONTEXT, header)
        val res = MockHttpServletResponse()

        var captured: AuthPrincipal? = null
        var capturedRaw: String? = null
        filter.doFilter(req, res, FilterChain { _, _ ->
            captured = AuthContextHolder.get()
            capturedRaw = AuthContextHolder.getRawHeader()
        })

        assertThat(res.status).isEqualTo(200)
        assertThat(captured?.userCode).isEqualTo("U-ADMIN")
        assertThat(capturedRaw).isEqualTo(header)
        assertThat(AuthContextHolder.get()).isNull()
        assertThat(AuthContextHolder.getRawHeader()).isNull()
    }

    @Test
    fun `allows publicPaths without headers when enforce is true`() {
        val filter = AuthContextFilter(WavesAuthProperties().apply { enforce = true; internalSecret = secret }, mapper)
        for (path in listOf("/actuator/health", "/actuator/prometheus", "/api/auth/login", "/api/auth/logout")) {
            val req = MockHttpServletRequest("GET", path)
            val res = MockHttpServletResponse()
            var called = false
            filter.doFilter(req, res, FilterChain { _, _ -> called = true })
            assertThat(called).isTrue()
            assertThat(res.status).isEqualTo(200)
        }
    }

    @Test
    fun `internal paths require INTERNAL_SERVICE token and reject user or missing token`() {
        val filter = AuthContextFilter(WavesAuthProperties().apply { enforce = true; internalSecret = secret }, mapper)

        // missing token -> 401
        val noTokenRes = MockHttpServletResponse()
        filter.doFilter(MockHttpServletRequest("POST", "/api/auth/internal/introspect"), noTokenRes, FilterChain { _, _ -> })
        assertThat(noTokenRes.status).isEqualTo(401)

        // user token on internal path -> 403
        val userReq = MockHttpServletRequest("POST", "/api/auth/internal/introspect")
        userReq.addHeader(
            AuthHeaders.HEADER_AUTH_CONTEXT,
            WavesAuthTokenCodec.sign(AuthPrincipal(type = PrincipalType.USER, userCode = "U-1"), secret),
        )
        val userRes = MockHttpServletResponse()
        filter.doFilter(userReq, userRes, FilterChain { _, _ -> })
        assertThat(userRes.status).isEqualTo(403)

        // valid internal token -> 200
        val internalReq = MockHttpServletRequest("POST", "/api/auth/internal/introspect")
        internalReq.addHeader(
            AuthHeaders.HEADER_INTERNAL_TOKEN,
            WavesAuthTokenCodec.sign(
                AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-gateway"),
                secret,
            ),
        )
        val internalRes = MockHttpServletResponse()
        var internalCalled = false
        filter.doFilter(internalReq, internalRes, FilterChain { _, _ ->
            internalCalled = true
            assertThat(AuthContextHolder.get()?.isInternalService()).isTrue()
        })
        assertThat(internalCalled).isTrue()
        assertThat(internalRes.status).isEqualTo(200)
    }
}
