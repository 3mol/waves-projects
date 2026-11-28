package cc.miaooo.waves.gateway.security

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.data.redis.core.ReactiveValueOperations
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import reactor.test.StepVerifier

/**
 * #73 会话解析器单测：
 * - HttpSessionResolver 经桩 ExchangeFunction 验证 introspect 契约（成功/业务失败/网络失败）
 * - RedisSessionResolver 验证会话命中、过期、禁用用户与非 ACTIVE 状态拒绝
 */
@Tag("gateway")
@ExtendWith(MockitoExtension::class)
class SessionResolverTest {

    private val mapper = jacksonObjectMapper()
    private val secret = "resolver-test-secret-0123456789abcdef"

    private val properties = GatewayAuthProperties().apply {
        internalSecret = secret
        contextTtlSeconds = 60L
    }

    private fun introspectBody(payload: IntrospectPayload?, code: Int = 200): String =
        mapper.writeValueAsString(ResponseDto(code = code, data = payload))

    private fun json(vararg pairs: Pair<String, Any>): String =
        mapper.writeValueAsString(mapOf(*pairs))

    // ———— HttpSessionResolver（HTTP introspect 模式） ————

    @Test
    @DisplayName("http resolve：introspect 返回有效载荷时映射为用户 AuthPrincipal")
    fun shouldResolveUserPrincipalFromIntrospect() {
        var requestedPath: String? = null
        var internalTokenHeader: String? = null
        val builder = WebClient.builder().exchangeFunction { request ->
            requestedPath = request.url().path
            internalTokenHeader = request.headers().getFirst("X-Waves-Internal-Token")
            Mono.just(
                org.springframework.web.reactive.function.client.ClientResponse
                    .create(HttpStatus.OK)
                    .header("Content-Type", "application/json")
                    .body(
                        introspectBody(
                            IntrospectPayload(
                                valid = true,
                                userCode = "U-1",
                                username = "alice",
                                displayName = "Alice",
                                roles = setOf("OPERATOR"),
                                permissions = setOf("goods:sku:read"),
                                sessionId = "sid-1",
                            ),
                        ),
                    )
                    .build(),
            )
        }
        val resolver = HttpSessionResolver(builder, properties, mapper)

        val principal = resolver.resolve("raw-token").block()!!

        assertThat(principal.userCode).isEqualTo("U-1")
        assertThat(principal.username).isEqualTo("alice")
        assertThat(principal.roles).containsExactly("OPERATOR")
        assertThat(principal.sessionId).isEqualTo("sid-1")
        // 回源请求打到内部 introspect 端点，且携带网关签发的内部凭证
        assertThat(requestedPath).isEqualTo("/api/auth/internal/introspect")
        assertThat(WavesAuthTokenCodec.verify(internalTokenHeader!!, secret)?.serviceName).isEqualTo("waves-gateway")
    }

    @Test
    @DisplayName("http resolve：introspect 业务失败（code!=200）时返回空")
    fun shouldReturnEmptyOnBusinessError() {
        val builder = WebClient.builder().exchangeFunction {
            Mono.just(
                org.springframework.web.reactive.function.client.ClientResponse
                    .create(HttpStatus.OK)
                    .header("Content-Type", "application/json")
                    .body(introspectBody(null, code = 500))
                    .build(),
            )
        }
        val resolver = HttpSessionResolver(builder, properties, mapper)

        StepVerifier.create(resolver.resolve("raw-token")).verifyComplete()
    }

    @Test
    @DisplayName("http resolve：introspect 载荷 valid=false 时返回空")
    fun shouldReturnEmptyWhenIntrospectInvalid() {
        val builder = WebClient.builder().exchangeFunction {
            Mono.just(
                org.springframework.web.reactive.function.client.ClientResponse
                    .create(HttpStatus.OK)
                    .header("Content-Type", "application/json")
                    .body(introspectBody(IntrospectPayload(valid = false)))
                    .build(),
            )
        }
        val resolver = HttpSessionResolver(builder, properties, mapper)

        StepVerifier.create(resolver.resolve("raw-token")).verifyComplete()
    }

    @Test
    @DisplayName("http resolve：auth 服务不可达（网络错误）时降级为空不向上抛")
    fun shouldDegradeToEmptyWhenAuthServiceDown() {
        val builder = WebClient.builder().exchangeFunction { Mono.error(RuntimeException("connect refused")) }
        val resolver = HttpSessionResolver(builder, properties, mapper)

        StepVerifier.create(resolver.resolve("raw-token")).verifyComplete()
    }

    // ———— RedisSessionResolver（redis 会话直读模式） ————

    @Mock private lateinit var redisTemplate: ReactiveStringRedisTemplate
    @Mock private lateinit var valueOps: ReactiveValueOperations<String, String>

    private fun redisResolver(): RedisSessionResolver =
        RedisSessionResolver(redisTemplate, WebClient.builder(), properties, mapper)

    private fun activeAuthzJson(): String = json(
        "userCode" to "U-2",
        "status" to "ACTIVE",
        "roles" to listOf("OPERATOR"),
        "permissions" to listOf("goods:sku:read"),
    )

    @Test
    @DisplayName("redis resolve：有效会话且授权缓存命中时返回用户 Principal")
    fun shouldResolvePrincipalFromRedisSessionAndAuthzCache() {
        val token = "redis-token"
        val sessionKey = "waves:auth:session:" + WavesAuthTokenCodec.sha256Hex(token)
        val now = System.currentTimeMillis()
        val sessionJson = json(
            "sessionId" to "sid-2",
            "userCode" to "U-2",
            "username" to "bob",
            "displayName" to "Bob",
            "loginAt" to now,
            "lastActiveAt" to now,
            "maxExpireAt" to now + 3_600_000,
        )
        Mockito.`when`(redisTemplate.opsForValue()).thenReturn(valueOps)
        Mockito.`when`(valueOps.get(sessionKey)).thenReturn(Mono.just(sessionJson))
        Mockito.`when`(valueOps.get("waves:auth:user-authz:U-2")).thenReturn(Mono.just(activeAuthzJson()))

        val principal = redisResolver().resolve(token).block()!!

        assertThat(principal.userCode).isEqualTo("U-2")
        assertThat(principal.username).isEqualTo("bob")
        assertThat(principal.sessionId).isEqualTo("sid-2")
        assertThat(principal.roles).containsExactly("OPERATOR")
    }

    @Test
    @DisplayName("redis resolve：会话超过最长生命周期时视为失效")
    fun shouldRejectExpiredSession() {
        val token = "expired-token"
        val sessionKey = "waves:auth:session:" + WavesAuthTokenCodec.sha256Hex(token)
        val past = System.currentTimeMillis() - 1_000
        val sessionJson = json(
            "sessionId" to "sid-3",
            "userCode" to "U-3",
            "username" to "carol",
            "lastActiveAt" to past,
            "maxExpireAt" to past,
        )
        Mockito.`when`(redisTemplate.opsForValue()).thenReturn(valueOps)
        Mockito.`when`(valueOps.get(sessionKey)).thenReturn(Mono.just(sessionJson))

        StepVerifier.create(redisResolver().resolve(token)).verifyComplete()
    }

    @Test
    @DisplayName("redis resolve：用户状态非 ACTIVE（被禁用）时拒绝解析")
    fun shouldRejectDisabledUserByAuthzStatus() {
        val token = "disabled-token"
        val sessionKey = "waves:auth:session:" + WavesAuthTokenCodec.sha256Hex(token)
        val now = System.currentTimeMillis()
        val sessionJson = json(
            "sessionId" to "sid-4",
            "userCode" to "U-4",
            "username" to "dave",
            "lastActiveAt" to now,
            "maxExpireAt" to now + 3_600_000,
        )
        val disabledAuthz = json(
            "userCode" to "U-4",
            "status" to "DISABLED",
            "roles" to emptyList<String>(),
            "permissions" to emptyList<String>(),
        )
        Mockito.`when`(redisTemplate.opsForValue()).thenReturn(valueOps)
        Mockito.`when`(valueOps.get(sessionKey)).thenReturn(Mono.just(sessionJson))
        Mockito.`when`(valueOps.get("waves:auth:user-authz:U-4")).thenReturn(Mono.just(disabledAuthz))

        StepVerifier.create(redisResolver().resolve(token)).verifyComplete()
    }

    @Test
    @DisplayName("redis resolve：会话键不存在时返回空")
    fun shouldReturnEmptyWhenSessionMissing() {
        Mockito.`when`(redisTemplate.opsForValue()).thenReturn(valueOps)
        Mockito.`when`(valueOps.get(org.mockito.ArgumentMatchers.anyString() ?: "stub"))
            .thenReturn(Mono.empty())

        StepVerifier.create(redisResolver().resolve("unknown-token")).verifyComplete()
    }
}
