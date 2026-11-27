package cc.miaooo.waves.common.security

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class WavesAuthTokenCodecTest {

    private val secret = "test-secret-0123456789abcdef0123456789"

    @Test
    fun `sign and verify round trip succeeds for user and internal service`() {
        val user = AuthPrincipal(
            type = PrincipalType.USER,
            userCode = "U-001",
            username = "alice",
            displayName = "Alice",
            roles = setOf("OPERATOR"),
            permissions = setOf("goods:sku:read"),
            sessionId = "sid-1",
        )
        val token = WavesAuthTokenCodec.sign(user, secret, ttlSeconds = 60L, nowEpochSeconds = 1_000L)
        val verified = WavesAuthTokenCodec.verify(token, secret, nowEpochSeconds = 1_059L)

        assertThat(verified).isNotNull
        assertThat(verified!!.type).isEqualTo(PrincipalType.USER)
        assertThat(verified.userCode).isEqualTo("U-001")
        assertThat(verified.roles).containsExactly("OPERATOR")
        assertThat(verified.permissions).containsExactly("goods:sku:read")
        assertThat(verified.exp).isEqualTo(1_060L)
    }

    @Test
    fun `rejects tampered payload`() {
        val user = AuthPrincipal(type = PrincipalType.USER, userCode = "U-001", roles = setOf("VIEWER"))
        val token = WavesAuthTokenCodec.sign(user, secret, ttlSeconds = 60L, nowEpochSeconds = 1_000L)
        val parts = token.split('.')
        val tamperedPayload = "eyJ0eXBlIjoiVVNFUiIsInVzZXJDb2RlIjoiVS0wMDEiLCJyb2xlcyI6WyJBRE1JTiJdLCJleHAiOjEwNjB9"
        val tampered = "$tamperedPayload.${parts[1]}"

        assertThat(WavesAuthTokenCodec.verify(tampered, secret, nowEpochSeconds = 1_010L)).isNull()
    }

    @Test
    fun `rejects wrong secret and malformed tokens`() {
        val svc = AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-task", actAsUser = "U-001")
        val token = WavesAuthTokenCodec.sign(svc, secret, ttlSeconds = 60L, nowEpochSeconds = 1_000L)

        assertThat(WavesAuthTokenCodec.verify(token, "wrong-secret", nowEpochSeconds = 1_010L)).isNull()
        assertThat(WavesAuthTokenCodec.verify("not-a-token", secret, nowEpochSeconds = 1_010L)).isNull()
        assertThat(WavesAuthTokenCodec.verify("a.b.c", secret, nowEpochSeconds = 1_010L)).isNull()
        assertThat(WavesAuthTokenCodec.verify("", secret, nowEpochSeconds = 1_010L)).isNull()
    }

    @Test
    fun `rejects expired token at or after exp`() {
        val user = AuthPrincipal(type = PrincipalType.USER, userCode = "U-001")
        val token = WavesAuthTokenCodec.sign(user, secret, ttlSeconds = 60L, nowEpochSeconds = 1_000L)

        assertThat(WavesAuthTokenCodec.verify(token, secret, nowEpochSeconds = 1_060L)).isNull()
        assertThat(WavesAuthTokenCodec.verify(token, secret, nowEpochSeconds = 1_061L)).isNull()
    }

    @Test
    fun `sha256Hex produces deterministic 64-char hex digest`() {
        val h1 = WavesAuthTokenCodec.sha256Hex("sample-token")
        val h2 = WavesAuthTokenCodec.sha256Hex("sample-token")
        val h3 = WavesAuthTokenCodec.sha256Hex("other-token")

        assertThat(h1).hasSize(64).isEqualTo(h2).isNotEqualTo(h3)
    }
}
