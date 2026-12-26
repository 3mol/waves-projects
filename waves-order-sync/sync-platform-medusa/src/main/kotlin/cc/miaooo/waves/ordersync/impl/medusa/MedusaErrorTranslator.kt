package cc.miaooo.waves.ordersync.impl.medusa

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException

data class TranslatedMedusaError(
    val errorCode: String,
    val errorSummary: String,
    val httpStatus: Int?,
    val retryable: Boolean,
    val rawError: String?,
)

/**
 * 将 Medusa Admin API 常见 HTTP/协议错误翻译为简洁的中文根因摘要，并对原始返回脱敏截断。
 */
object MedusaErrorTranslator {

    private const val MAX_RAW_LENGTH = 1000
    private val BASIC_CREDENTIAL_REGEX = Regex("""Basic\s+[A-Za-z0-9+/=]+""")

    fun translate(ex: Throwable, objectMapper: ObjectMapper = jacksonObjectMapper()): TranslatedMedusaError =
        when (ex) {
            is HttpClientErrorException -> translateClientError(ex, objectMapper)
            is HttpServerErrorException -> {
                val status = ex.statusCode.value()
                TranslatedMedusaError(
                    errorCode = "UPSTREAM_UNAVAILABLE",
                    errorSummary = "Medusa 服务暂时不可用（HTTP $status）",
                    httpStatus = status,
                    retryable = true,
                    rawError = sanitizeRaw(ex.responseBodyAsString.ifBlank { ex.message }),
                )
            }
            is ResourceAccessException -> TranslatedMedusaError(
                errorCode = "NETWORK_TIMEOUT",
                errorSummary = "连接 Medusa 超时或网络不可达，服务暂时不可用",
                httpStatus = null,
                retryable = true,
                rawError = sanitizeRaw(ex.message),
            )
            else -> TranslatedMedusaError(
                errorCode = "UNEXPECTED_ERROR",
                errorSummary = "调用 Medusa 发生异常：${ex.message ?: "未知错误"}",
                httpStatus = null,
                retryable = true,
                rawError = sanitizeRaw(ex.message),
            )
        }

    private fun translateClientError(
        ex: HttpClientErrorException,
        objectMapper: ObjectMapper,
    ): TranslatedMedusaError {
        val status = ex.statusCode.value()
        val rawBody = ex.responseBodyAsString
        val sanitizedRaw = sanitizeRaw(rawBody.ifBlank { ex.message })
        val detailMessage = extractMessage(rawBody, objectMapper).ifBlank { ex.statusText }
        val lower = detailMessage.lowercase()

        return when {
            status == 401 || status == 403 -> TranslatedMedusaError(
                errorCode = "AUTH_FAILED",
                errorSummary = "API Key 无效或无权限（HTTP $status）",
                httpStatus = status,
                retryable = false,
                rawError = sanitizedRaw,
            )
            status == 404 -> TranslatedMedusaError(
                errorCode = "RESOURCE_NOT_FOUND",
                errorSummary = "Medusa 目标资源不存在（HTTP 404）",
                httpStatus = 404,
                retryable = false,
                rawError = sanitizedRaw,
            )
            status == 429 -> TranslatedMedusaError(
                errorCode = "RATE_LIMITED",
                errorSummary = "Medusa 触发限流，服务暂时不可用（HTTP 429）",
                httpStatus = 429,
                retryable = true,
                rawError = sanitizedRaw,
            )
            (lower.contains("already exists") || lower.contains("duplicate")) && lower.contains("sku") ->
                TranslatedMedusaError(
                    errorCode = "SKU_CONFLICT",
                    errorSummary = "SKU 在 Medusa 中已存在（HTTP $status）",
                    httpStatus = status,
                    retryable = false,
                    rawError = sanitizedRaw,
                )
            (lower.contains("already exists") || lower.contains("duplicate")) && lower.contains("handle") ->
                TranslatedMedusaError(
                    errorCode = "HANDLE_CONFLICT",
                    errorSummary = "链接标识在 Medusa 中已存在（HTTP $status）",
                    httpStatus = status,
                    retryable = false,
                    rawError = sanitizedRaw,
                )
            lower.contains("shipping_profile") || lower.contains("sales_channel") ->
                TranslatedMedusaError(
                    errorCode = "CHANNEL_CONFIG_INVALID",
                    errorSummary = "运费方案或销售渠道已失效（HTTP $status）",
                    httpStatus = status,
                    retryable = false,
                    rawError = sanitizedRaw,
                )
            else -> TranslatedMedusaError(
                errorCode = "INVALID_REQUEST",
                errorSummary = "Medusa 参数校验失败（HTTP $status）：$detailMessage",
                httpStatus = status,
                retryable = false,
                rawError = sanitizedRaw,
            )
        }
    }

    private fun extractMessage(rawBody: String, objectMapper: ObjectMapper): String {
        if (rawBody.isBlank()) return ""
        return runCatching {
            val node = objectMapper.readTree(rawBody)
            node.path("message").asText("").trim()
                .ifEmpty { node.path("error").asText("").trim() }
        }.getOrDefault("")
    }

    internal fun sanitizeRaw(raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val masked = text.replace(BASIC_CREDENTIAL_REGEX, "Basic ***")
        return if (masked.length > MAX_RAW_LENGTH) {
            masked.take(MAX_RAW_LENGTH) + "..."
        } else {
            masked
        }
    }
}
