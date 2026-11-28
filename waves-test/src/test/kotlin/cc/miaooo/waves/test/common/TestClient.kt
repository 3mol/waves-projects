package cc.miaooo.waves.test.common

import cc.miaooo.waves.common.dto.PageResponse
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import org.springframework.web.util.UriComponentsBuilder

/**
 * Structured test assertion failure carrying full HTTP context (method, URL, status,
 * business code/message, and raw response body) for immediate E2E diagnosis.
 */
class TestClientError(
    val method: HttpMethod,
    val url: String,
    val httpStatus: Int,
    val businessCode: Int?,
    val businessMessage: String?,
    val responseBody: String,
) : AssertionError(
    "$method $url -> HTTP $httpStatus, businessCode=$businessCode, message=$businessMessage, body=$responseBody"
)

/**
 * Assert that executing [block] fails with a [TestClientError] matching [expectedCode]
 * (typically a `BusinessException.*` constant).
 */
fun assertErrorCode(expectedCode: Int, block: () -> Any?): TestClientError {
    val thrown = try {
        val result = block()
        throw AssertionError(
            "Expected business error code $expectedCode, but request succeeded with data: $result"
        )
    } catch (e: TestClientError) {
        e
    }
    if (thrown.businessCode != expectedCode) {
        throw AssertionError(
            "Expected business error code $expectedCode, but got ${thrown.businessCode}: ${thrown.message}",
            thrown
        )
    }
    return thrown
}

/**
 * Thin HTTP wrapper for E2E tests built on Spring Boot 3.4 [RestClient] and Jackson
 * [TypeReference]. Unmarshals `ResponseDto` envelopes and exposes the `data` payload
 * directly, throwing [TestClientError] on non-2xx HTTP status or non-200 business codes.
 */
class TestClient(
    val baseUrl: String,
    @PublishedApi internal val restClient: RestClient = RestClient.builder().build(),
    @PublishedApi internal val mapper: ObjectMapper = defaultMapper(),
    private val headersProvider: (() -> Map<String, String>)? = null,
) {

    data class RawHttpResponse(
        val statusCode: Int,
        val body: String,
        val headers: Map<String, List<String>> = emptyMap(),
    ) {
        fun firstHeader(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
    }

    fun <T> get(path: String, typeRef: TypeReference<T>): T =
        exchange(HttpMethod.GET, path, null, typeRef)

    fun <T> post(path: String, body: Any? = null, typeRef: TypeReference<T>): T =
        exchange(HttpMethod.POST, path, body, typeRef)

    fun <T> put(path: String, body: Any? = null, typeRef: TypeReference<T>): T =
        exchange(HttpMethod.PUT, path, body, typeRef)

    fun <T> delete(path: String, typeRef: TypeReference<T>): T =
        exchange(HttpMethod.DELETE, path, null, typeRef)

    inline fun <reified T> get(path: String): T =
        get(path, object : TypeReference<T>() {})

    inline fun <reified T> post(path: String, body: Any? = null): T =
        post(path, body, object : TypeReference<T>() {})

    inline fun <reified T> put(path: String, body: Any? = null): T =
        put(path, body, object : TypeReference<T>() {})

    inline fun <reified T> delete(path: String): T =
        delete(path, object : TypeReference<T>() {})

    inline fun <reified T> getPage(path: String): PageResponse<T> =
        get(path, object : TypeReference<PageResponse<T>>() {})

    inline fun <reified T> getList(path: String): List<T> =
        get(path, object : TypeReference<List<T>>() {})

    /**
     * Fetch all items across a paginated endpoint (for list assertions under persistent DBs).
     */
    inline fun <reified T> getAllPages(path: String, pageSize: Int = 200): List<T> {
        val typeRef = object : TypeReference<PageResponse<T>>() {}
        val sep = if ('?' in path) '&' else '?'
        val result = mutableListOf<T>()
        var page = 0
        while (true) {
            val pageResp = get("$path${sep}page=$page&size=$pageSize", typeRef)
            result += pageResp.content
            if (pageResp.content.isEmpty() || result.size >= pageResp.total) {
                break
            }
            page++
        }
        return result
    }

    /**
     * Like [get] but returns null on non-2xx HTTP status, non-200 business code, or null data payload.
     */
    inline fun <reified T> getOrNull(path: String): T? {
        val raw = executeRaw(HttpMethod.GET, path, null)
        if (raw.statusCode !in 200..299) return null
        val root = runCatching { mapper.readTree(raw.body) }.getOrNull() ?: return null
        val code = root["code"]?.takeIf { !it.isNull }?.asInt()
        if (code != 200) return null
        val dataNode = root["data"] ?: return null
        if (dataNode.isNull) return null
        return mapper.convertValue(dataNode, object : TypeReference<T>() {})
    }

    fun raw(
        method: HttpMethod,
        path: String,
        body: Any? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): RawHttpResponse =
        executeRaw(method, path, body, extraHeaders)

    fun assertErrorCode(expectedCode: Int, block: TestClient.() -> Any?): TestClientError =
        cc.miaooo.waves.test.common.assertErrorCode(expectedCode) { this.block() }

    @PublishedApi
    internal fun executeRaw(
        method: HttpMethod,
        path: String,
        body: Any?,
        extraHeaders: Map<String, String> = emptyMap(),
    ): RawHttpResponse {
        val fullUrl = "$baseUrl$path"
        val uri = UriComponentsBuilder.fromUriString(fullUrl).encode().build().toUri()
        val spec = restClient.method(method).uri(uri).accept(MediaType.APPLICATION_JSON)
        headersProvider?.invoke()?.forEach { (k, v) -> spec.header(k, v) }
        extraHeaders.forEach { (k, v) -> spec.header(k, v) }
        if (body != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(mapper.writeValueAsString(body))
        }
        return spec.exchange { _, res ->
            val rawBody = res.body.readAllBytes().toString(Charsets.UTF_8)
            val responseHeaders = res.headers.entries.associate { (k, v) -> k to v.toList() }
            RawHttpResponse(res.statusCode.value(), rawBody, responseHeaders)
        } ?: RawHttpResponse(0, "")
    }

    @PublishedApi
    internal fun <T> exchange(method: HttpMethod, path: String, body: Any?, typeRef: TypeReference<T>): T {
        val fullUrl = "$baseUrl$path"
        val raw = executeRaw(method, path, body)
        if (raw.statusCode !in 200..299) {
            throw TestClientError(method, fullUrl, raw.statusCode, null, null, raw.body)
        }
        val root = try {
            mapper.readTree(raw.body)
        } catch (e: Exception) {
            throw TestClientError(method, fullUrl, raw.statusCode, null, "Invalid JSON response: ${e.message}", raw.body)
        }
        val code = root["code"]?.takeIf { !it.isNull }?.asInt()
        val message = root["message"]?.takeIf { !it.isNull }?.asText()
        if (code != 200) {
            throw TestClientError(method, fullUrl, raw.statusCode, code, message, raw.body)
        }
        if (typeRef.type == Unit::class.java) {
            @Suppress("UNCHECKED_CAST")
            return Unit as T
        }
        val dataNode = root["data"]
        if (dataNode == null || dataNode.isNull) {
            throw TestClientError(method, fullUrl, raw.statusCode, code, "Response code=200 but data is null", raw.body)
        }
        return mapper.convertValue(dataNode, typeRef)
    }

    companion object {
        fun defaultMapper(): ObjectMapper = jacksonObjectMapper()
            .registerModule(JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

        fun forService(baseUrl: String): TestClient =
            TestClient(baseUrl = baseUrl, headersProvider = { TestAuth.headersFor(baseUrl) })

        fun withBearer(baseUrl: String, token: String): TestClient =
            TestClient(baseUrl = baseUrl, headersProvider = { mapOf(HttpHeaders.AUTHORIZATION to "Bearer $token") })
    }
}
