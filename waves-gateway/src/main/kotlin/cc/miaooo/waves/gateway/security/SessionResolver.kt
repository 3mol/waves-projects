package cc.miaooo.waves.gateway.security

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.time.Duration

@Configuration
@EnableConfigurationProperties(GatewayAuthProperties::class)
class GatewayAuthConfiguration

interface SessionResolver {
    fun resolve(rawToken: String): Mono<AuthPrincipal>
}

data class IntrospectPayload(
    val valid: Boolean = false,
    val userCode: String? = null,
    val username: String? = null,
    val displayName: String? = null,
    val roles: Set<String> = emptySet(),
    val permissions: Set<String> = emptySet(),
    val sessionId: String? = null,
    val exp: Long = 0L,
)

data class SessionCacheRecord(
    val sessionId: String = "",
    val userCode: String = "",
    val username: String = "",
    val displayName: String = "",
    val loginAt: Long = 0L,
    val lastActiveAt: Long = 0L,
    val maxExpireAt: Long = 0L,
    val ip: String? = null,
    val userAgent: String? = null,
)

data class AuthzCacheRecord(
    val userCode: String = "",
    val status: String = "",
    val roles: Set<String> = emptySet(),
    val permissions: Set<String> = emptySet(),
)

@Component
@ConditionalOnProperty(name = ["waves.gateway.auth.mode"], havingValue = "http", matchIfMissing = true)
class HttpSessionResolver(
    webClientBuilder: WebClient.Builder,
    private val properties: GatewayAuthProperties,
    private val objectMapper: ObjectMapper,
) : SessionResolver {

    private val log = LoggerFactory.getLogger(javaClass)
    private val webClient = webClientBuilder.baseUrl(properties.authServiceUrl).build()

    override fun resolve(rawToken: String): Mono<AuthPrincipal> {
        val internalToken = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-gateway"),
            properties.internalSecret,
            properties.contextTtlSeconds,
        )
        return webClient.post()
            .uri("/api/auth/internal/introspect")
            .header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalToken)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(mapOf("token" to rawToken))
            .retrieve()
            .bodyToMono(String::class.java)
            .flatMap { raw ->
                val resp = objectMapper.readValue(
                    raw,
                    object : TypeReference<ResponseDto<IntrospectPayload>>() {},
                )
                val data = resp.data
                if (resp.code == 200 && data != null && data.valid && data.userCode != null) {
                    Mono.just(
                        AuthPrincipal(
                            type = PrincipalType.USER,
                            userCode = data.userCode,
                            username = data.username,
                            displayName = data.displayName,
                            roles = data.roles,
                            permissions = data.permissions,
                            sessionId = data.sessionId,
                        ),
                    )
                } else {
                    Mono.empty()
                }
            }
            .onErrorResume { err ->
                log.warn("Failed to introspect session via waves-auth: {}", err.message)
                Mono.empty()
            }
    }
}

@Component
@ConditionalOnProperty(name = ["waves.gateway.auth.mode"], havingValue = "redis")
class RedisSessionResolver(
    private val redisTemplate: ReactiveStringRedisTemplate,
    webClientBuilder: WebClient.Builder,
    private val properties: GatewayAuthProperties,
    private val objectMapper: ObjectMapper,
) : SessionResolver {

    private val log = LoggerFactory.getLogger(javaClass)
    private val webClient = webClientBuilder.baseUrl(properties.authServiceUrl).build()

    override fun resolve(rawToken: String): Mono<AuthPrincipal> {
        val tokenHash = WavesAuthTokenCodec.sha256Hex(rawToken)
        val sessionKey = "waves:auth:session:$tokenHash"
        val nowMillis = System.currentTimeMillis()

        return redisTemplate.opsForValue().get(sessionKey)
            .flatMap { rawSession ->
                val session = runCatching {
                    objectMapper.readValue(rawSession, SessionCacheRecord::class.java)
                }.getOrNull()
                if (session == null || session.userCode.isBlank() || nowMillis >= session.maxExpireAt) {
                    Mono.empty()
                } else {
                    maybeRenewSession(sessionKey, session, nowMillis)
                    loadUserAuthz(session.userCode).flatMap { authz ->
                        if (authz.status != "ACTIVE") {
                            Mono.empty()
                        } else {
                            Mono.just(
                                AuthPrincipal(
                                    type = PrincipalType.USER,
                                    userCode = session.userCode,
                                    username = session.username,
                                    displayName = session.displayName,
                                    roles = authz.roles,
                                    permissions = authz.permissions,
                                    sessionId = session.sessionId,
                                ),
                            )
                        }
                    }
                }
            }
            .onErrorResume { err ->
                log.warn("Failed to resolve session from Redis: {}", err.message)
                Mono.empty()
            }
    }

    private fun loadUserAuthz(userCode: String): Mono<AuthzCacheRecord> {
        val authzKey = "waves:auth:user-authz:$userCode"
        return redisTemplate.opsForValue().get(authzKey)
            .flatMap { raw ->
                val parsed = runCatching { objectMapper.readValue(raw, AuthzCacheRecord::class.java) }.getOrNull()
                if (parsed != null) Mono.just(parsed) else Mono.empty()
            }
            .switchIfEmpty(Mono.defer { fetchAndCacheUserAuthz(userCode) })
    }

    private fun fetchAndCacheUserAuthz(userCode: String): Mono<AuthzCacheRecord> {
        val internalToken = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-gateway"),
            properties.internalSecret,
            properties.contextTtlSeconds,
        )
        return webClient.get()
            .uri("/api/auth/internal/user-authz/{userCode}", userCode)
            .header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalToken)
            .retrieve()
            .bodyToMono(String::class.java)
            .flatMap { raw ->
                val resp = objectMapper.readValue(
                    raw,
                    object : TypeReference<ResponseDto<AuthzCacheRecord>>() {},
                )
                val data = resp.data
                if (resp.code == 200 && data != null) {
                    val ttl = Duration.ofSeconds(properties.authzCacheTtlSeconds)
                    redisTemplate.opsForValue()
                        .set("waves:auth:user-authz:$userCode", objectMapper.writeValueAsString(data), ttl)
                        .thenReturn(data)
                        .onErrorReturn(data)
                } else {
                    Mono.empty()
                }
            }
            .onErrorResume { err ->
                log.warn("Failed to reload user authz for {}: {}", userCode, err.message)
                Mono.empty()
            }
    }

    private fun maybeRenewSession(sessionKey: String, session: SessionCacheRecord, nowMillis: Long) {
        if (nowMillis - session.lastActiveAt <= properties.slidingRenewThresholdSeconds * 1_000L) {
            return
        }
        val remaining = session.maxExpireAt - nowMillis
        if (remaining <= 0L) return
        val ttlMillis = minOf(properties.sessionTtlSeconds * 1_000L, remaining)
        val updated = session.copy(lastActiveAt = nowMillis)
        val json = objectMapper.writeValueAsString(updated)
        redisTemplate.opsForValue()
            .set(sessionKey, json, Duration.ofMillis(ttlMillis))
            .subscribe(
                {},
                { err -> log.debug("Failed to renew session {}: {}", session.sessionId, err.message) },
            )
    }
}
