package cc.miaooo.waves.demo.client

import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.logging.DemoEventLogger
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.MDC
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

class DemoApiException(
    val httpStatus: Int,
    val errorCode: Int?,
    override val message: String,
    val traceId: String? = null,
) : RuntimeException(message)

/**
 * 自写 HTTP 客户端：统一经网关 /api 入口访问业务服务，支持按 actor 缓存 Bearer Token、
 * 401 自动重新登录续期、附带 W3C baggage 关联下游日志。
 */
@Component
class RoleHttpClient(
    props: DemoProperties,
    private val objectMapper: ObjectMapper,
    private val eventLogger: DemoEventLogger,
) {
    private val baseUrl = props.gatewayBaseUrl.trimEnd('/')
    private val adminUsername = props.adminUsername
    private val adminPassword = props.adminPassword
    private val demoUserPassword = props.demoUserPassword

    private val restClient: RestClient = RestClient.builder()
        .baseUrl(baseUrl)
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofSeconds(5))
                setReadTimeout(Duration.ofSeconds(15))
            },
        )
        .build()

    private val tokenCache = ConcurrentHashMap<String, String>()
    private val loginLocks = ConcurrentHashMap<String, Any>()

    fun getJson(role: String, actor: String, runId: String, path: String): JsonNode =
        execute(role, actor, runId, "GET", path, null)

    fun postJson(role: String, actor: String, runId: String, path: String, body: Any? = null): JsonNode =
        execute(role, actor, runId, "POST", path, body)

    fun putJson(role: String, actor: String, runId: String, path: String, body: Any? = null): JsonNode =
        execute(role, actor, runId, "PUT", path, body)

    fun patchJson(role: String, actor: String, runId: String, path: String, body: Any? = null): JsonNode =
        execute(role, actor, runId, "PATCH", path, body)

    private fun execute(
        role: String,
        actor: String,
        runId: String,
        method: String,
        path: String,
        body: Any?,
        retriedAfter401: Boolean = false,
    ): JsonNode {
        val token = getOrLogin(actor, forceRefresh = false)
        val baggage = "demo.role=$role,demo.actor=$actor,demo.runId=$runId"
        val normalizedPath = if (path.startsWith("/")) path else "/$path"

        val spec = when (method) {
            "GET" -> restClient.get().uri(normalizedPath)
            "POST" -> restClient.post().uri(normalizedPath).contentType(MediaType.APPLICATION_JSON)
            "PUT" -> restClient.put().uri(normalizedPath).contentType(MediaType.APPLICATION_JSON)
            "PATCH" -> restClient.patch().uri(normalizedPath).contentType(MediaType.APPLICATION_JSON)
            else -> error("Unsupported HTTP method: $method")
        }

        val withHeaders = spec
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .header("baggage", baggage)

        val requestSpec = if (body != null && method != "GET") {
            (withHeaders as RestClient.RequestBodySpec).body(body)
        } else {
            withHeaders
        }

        return try {
            val response = requestSpec.retrieve().toEntity(String::class.java)
            val traceId = response.headers.getFirst("X-Trace-Id") ?: MDC.get("traceId")
            unwrap(response.statusCode.value(), response.body, traceId)
        } catch (ex: RestClientResponseException) {
            if (ex.statusCode.value() == 401 && !retriedAfter401) {
                eventLogger.control(
                    "session expired, re-logging in actor=$actor",
                    mapOf("role" to role, "actor" to actor, "runId" to runId, "path" to normalizedPath),
                )
                getOrLogin(actor, forceRefresh = true)
                return execute(role, actor, runId, method, path, body, retriedAfter401 = true)
            }
            val traceId = ex.responseHeaders?.getFirst("X-Trace-Id") ?: MDC.get("traceId")
            val parsed = parseError(ex.responseBodyAsString)
            throw DemoApiException(
                httpStatus = ex.statusCode.value(),
                errorCode = parsed.first,
                message = parsed.second ?: ex.message ?: "HTTP ${ex.statusCode.value()}",
                traceId = traceId,
            )
        }
    }

    private fun unwrap(httpStatus: Int, rawBody: String?, traceId: String?): JsonNode {
        if (rawBody.isNullOrBlank()) {
            return objectMapper.nullNode()
        }
        val root = objectMapper.readTree(rawBody)
        if (root.has("code")) {
            val code = root.path("code").asInt(-1)
            if (code != 200) {
                val msg = root.path("message").asText("业务错误 ($code)")
                throw DemoApiException(httpStatus = httpStatus, errorCode = code, message = msg, traceId = traceId)
            }
            return root.path("data")
        }
        return root
    }

    private fun parseError(rawBody: String?): Pair<Int?, String?> {
        if (rawBody.isNullOrBlank()) return null to null
        return runCatching {
            val root = objectMapper.readTree(rawBody)
            val code = if (root.has("code") && root.path("code").isInt) root.path("code").asInt() else null
            val msg = root.path("message").takeIf { !it.isMissingNode && !it.isNull }?.asText()
            code to msg
        }.getOrDefault(null to rawBody.take(200))
    }

    private fun getOrLogin(actor: String, forceRefresh: Boolean): String {
        if (!forceRefresh) {
            tokenCache[actor]?.let { return it }
        }
        val lock = loginLocks.computeIfAbsent(actor) { Any() }
        synchronized(lock) {
            if (!forceRefresh) {
                tokenCache[actor]?.let { return it }
            }
            val password = if (actor == adminUsername) adminPassword else demoUserPassword
            val resp = restClient.post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("username" to actor, "password" to password))
                .retrieve()
                .body(String::class.java)
                ?: throw DemoApiException(500, null, "登录返回空响应: actor=$actor")
            val data = unwrap(200, resp, MDC.get("traceId"))
            val token = data.path("token").asText("")
            if (token.isBlank()) {
                throw DemoApiException(500, null, "登录未返回 token: actor=$actor")
            }
            tokenCache[actor] = token
            return token
        }
    }
}
