package cc.miaooo.waves.common.security

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 内部认证上下文与内部服务凭证编解码器（纯 JDK + Jackson，无 Servlet/WebFlux 依赖）。
 * 格式：`Base64Url(JSON Payload) + "." + Base64Url(HMAC-SHA256)`。
 */
object WavesAuthTokenCodec {

    private const val HMAC_ALGORITHM = "HmacSHA256"

    private val mapper = jacksonObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    private val urlEncoder = Base64.getUrlEncoder().withoutPadding()
    private val urlDecoder = Base64.getUrlDecoder()

    fun sign(
        principal: AuthPrincipal,
        secret: String,
        ttlSeconds: Long = 60L,
        nowEpochSeconds: Long = Instant.now().epochSecond,
    ): String {
        require(secret.isNotBlank()) { "internalSecret must not be blank" }
        require(ttlSeconds > 0L) { "ttlSeconds must be positive" }
        val payload = principal.copy(exp = nowEpochSeconds + ttlSeconds)
        val payloadBytes = mapper.writeValueAsBytes(payload)
        val payloadB64 = urlEncoder.encodeToString(payloadBytes)
        val sigBytes = hmacSha256(payloadB64.toByteArray(StandardCharsets.UTF_8), secret)
        val sigB64 = urlEncoder.encodeToString(sigBytes)
        return "$payloadB64.$sigB64"
    }

    fun verify(
        token: String,
        secret: String,
        nowEpochSeconds: Long = Instant.now().epochSecond,
    ): AuthPrincipal? {
        if (token.isBlank() || secret.isBlank()) return null
        val dotIdx = token.indexOf('.')
        if (dotIdx <= 0 || dotIdx >= token.length - 1 || token.indexOf('.', dotIdx + 1) >= 0) {
            return null
        }
        val payloadB64 = token.substring(0, dotIdx)
        val sigB64 = token.substring(dotIdx + 1)
        return try {
            val actualSig = urlDecoder.decode(sigB64)
            val expectedSig = hmacSha256(payloadB64.toByteArray(StandardCharsets.UTF_8), secret)
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return null
            }
            val payloadBytes = urlDecoder.decode(payloadB64)
            val principal = mapper.readValue(payloadBytes, AuthPrincipal::class.java)
            if (principal.exp <= nowEpochSeconds) {
                return null
            }
            principal
        } catch (_: Exception) {
            null
        }
    }

    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun hmacSha256(data: ByteArray, secret: String): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), HMAC_ALGORITHM))
        return mac.doFinal(data)
    }
}
