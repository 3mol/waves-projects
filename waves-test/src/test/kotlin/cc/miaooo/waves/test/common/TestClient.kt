package cc.miaooo.waves.test.common

import cc.miaooo.waves.common.dto.ResponseDto
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.web.client.RestTemplate

/**
 * Thin HTTP wrapper for e2e tests. Unmarshals ResponseDto envelopes and exposes
 * the data payload directly. Throws AssertionError when the server returns a
 * non-200 business code so test failures point at the actual business error.
 */
class TestClient(
    val baseUrl: String,
    @PublishedApi internal val restTemplate: RestTemplate = RestTemplate(),
    @PublishedApi internal val mapper: ObjectMapper = jacksonObjectMapper()
        .registerModule(JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
) {
    @PublishedApi
    internal val jsonHeaders = HttpHeaders().apply { contentType = MediaType.APPLICATION_JSON }

    fun <T> post(path: String, body: Any, type: Class<T>): T =
        exchange(HttpMethod.POST, path, body, type)

    fun <T> put(path: String, body: Any?, type: Class<T>): T =
        exchange(HttpMethod.PUT, path, body, type)

    fun <T> get(path: String, type: Class<T>): T =
        exchange(HttpMethod.GET, path, null, type)

    inline fun <reified T> post(path: String, body: Any): T = post(path, body, T::class.java)
    inline fun <reified T> put(path: String, body: Any? = null): T = put(path, body, T::class.java)
    inline fun <reified T> get(path: String): T = get(path, T::class.java)

    /**
     * Like [get] but tolerates a null data payload (returns null instead of throwing).
     */
    inline fun <reified T> getOrNull(path: String): T? {
        val response = restTemplate.exchange(
            "$baseUrl$path",
            HttpMethod.GET,
            HttpEntity<Any>(jsonHeaders),
            ResponseDto::class.java
        ).body ?: return null
        if (response.code != 200) return null
        return mapper.convertValue(response.data, T::class.java)
    }

    @PublishedApi
    internal fun <T> exchange(method: HttpMethod, path: String, body: Any?, type: Class<T>): T {
        val entity = HttpEntity(body ?: Unit, jsonHeaders)
        @Suppress("UNCHECKED_CAST")
        val response = restTemplate.exchange(
            "$baseUrl$path",
            method,
            entity,
            ResponseDto::class.java
        ).body as ResponseDto<Any>
        if (response.code != 200) {
            throw AssertionError(
                "$method $baseUrl$path -> business code ${response.code}: ${response.message}"
            )
        }
        return mapper.convertValue(response.data, type)
    }
}
