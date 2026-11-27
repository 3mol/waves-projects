package cc.miaooo.waves.common.security

import feign.RequestTemplate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class WavesFeignAuthInterceptorTest {

    private val properties = WavesAuthProperties().apply {
        internalSecret = "feign-test-secret-32-bytes-minimum-key"
        contextTtlSeconds = 60L
    }

    private val interceptor = WavesFeignAuthInterceptor(properties, "waves-order")

    @AfterEach
    fun tearDown() {
        AuthContextHolder.clear()
    }

    @Test
    fun `forwards raw gateway auth context header verbatim when present`() {
        val raw = "raw-signed-header.value"
        AuthContextHolder.set(
            AuthPrincipal(type = PrincipalType.USER, userCode = "U-OP", username = "operator"),
            rawHeader = raw,
        )

        val template = RequestTemplate()
        interceptor.apply(template)

        assertThat(template.headers()[AuthHeaders.HEADER_AUTH_CONTEXT]).containsExactly(raw)
        assertThat(template.headers()).doesNotContainKey(AuthHeaders.HEADER_INTERNAL_TOKEN)
    }

    @Test
    fun `signs user auth context header when user principal has no raw header`() {
        AuthContextHolder.set(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-OP",
                username = "operator",
                roles = setOf("OPERATOR"),
                permissions = setOf("inventory:stock:read"),
            ),
            rawHeader = null,
        )

        val template = RequestTemplate()
        interceptor.apply(template)

        val header = template.headers()[AuthHeaders.HEADER_AUTH_CONTEXT]?.firstOrNull()
        assertThat(header).isNotBlank()
        val verified = WavesAuthTokenCodec.verify(header!!, properties.internalSecret)
        assertThat(verified?.type).isEqualTo(PrincipalType.USER)
        assertThat(verified?.userCode).isEqualTo("U-OP")
    }

    @Test
    fun `signs internal service token when no user principal exists in background thread`() {
        val template = RequestTemplate()
        interceptor.apply(template)

        val token = template.headers()[AuthHeaders.HEADER_INTERNAL_TOKEN]?.firstOrNull()
        assertThat(token).isNotBlank()
        assertThat(template.headers()).doesNotContainKey(AuthHeaders.HEADER_AUTH_CONTEXT)

        val verified = WavesAuthTokenCodec.verify(token!!, properties.internalSecret)
        assertThat(verified?.type).isEqualTo(PrincipalType.INTERNAL_SERVICE)
        assertThat(verified?.serviceName).isEqualTo("waves-order")
    }
}
