package cc.miaooo.waves.logging.support

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.util.AntPathMatcher
import java.net.URLDecoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 载荷与路径格式化、敏感字段脱敏及截断工具。
 */
class LogPayloadFormatter(
    private val objectMapper: ObjectMapper,
    private val properties: WavesLoggingProperties,
) {

    private val sensitiveKeys: Set<String> = properties.sensitiveFields
        .asSequence()
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
        .toSet()

    private val sensitiveJsonFieldPatterns: List<Pair<Regex, Regex>> = properties.sensitiveFields
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .map { field ->
            val escaped = Regex.escape(field)
            val quotedValue = Regex(
                "\"($escaped)\"\\s*:\\s*\"(?:[^\"\\\\]|\\\\.)*(?:\"|$)",
                setOf(RegexOption.IGNORE_CASE),
            )
            val primitiveValue = Regex(
                "\"($escaped)\"\\s*:\\s*(?!null\\b|\")([^,}\\]\\s]+)",
                setOf(RegexOption.IGNORE_CASE),
            )
            quotedValue to primitiveValue
        }
        .toList()

    fun formatTime(instant: Instant, zoneId: ZoneId): String =
        TIME_FORMATTER.format(instant.atZone(zoneId))

    fun formatParams(parameterMap: Map<String, Array<String>>): String {
        if (parameterMap.isEmpty()) return EMPTY_VALUE
        val rendered = parameterMap.entries.joinToString("&") { (key, values) ->
            if (isSensitiveKey(key)) {
                "$key=$MASK_VALUE"
            } else if (values.isEmpty()) {
                "$key="
            } else if (values.size == 1) {
                "$key=${collapseNewlines(values[0])}"
            } else {
                "$key=[${values.joinToString(",") { collapseNewlines(it) }}]"
            }
        }
        return truncate(rendered)
    }

    fun formatHttpBody(
        contentType: String?,
        cachedBytes: ByteArray?,
        characterEncoding: String?,
        truncatedByCache: Boolean,
    ): String {
        if (isMultipartContentType(contentType)) return MULTIPART_OMITTED
        if (isBinaryContentType(contentType)) return BINARY_OMITTED
        if (cachedBytes == null || cachedBytes.isEmpty()) return EMPTY_VALUE

        val charset = resolveCharset(characterEncoding)
        val raw = String(cachedBytes, charset).trim()
        if (raw.isEmpty()) return EMPTY_VALUE

        val formatted = when {
            isFormUrlEncoded(contentType) -> maskFormUrlEncoded(raw)
            isJsonContentType(contentType) || looksLikeJson(raw) -> formatJsonOrMaskRaw(raw)
            else -> collapseNewlines(raw)
        }
        return truncate(formatted, forceTruncatedSuffix = truncatedByCache)
    }

    fun formatKafkaPayload(value: Any?): String {
        if (value == null) return "null"
        val formatted = when (value) {
            is String -> {
                val trimmed = value.trim()
                if (trimmed.isEmpty()) "" else formatJsonOrMaskRaw(trimmed)
            }
            is ByteArray -> {
                if (value.isEmpty()) {
                    EMPTY_VALUE
                } else {
                    val decoded = String(value, StandardCharsets.UTF_8).trim()
                    if (decoded.isEmpty()) EMPTY_VALUE else formatJsonOrMaskRaw(decoded)
                }
            }
            else -> formatObjectPayload(value)
        }
        return truncate(formatted)
    }

    /**
     * 将单条载荷转换为可直接嵌入批量摘要 JSON 的已脱敏节点（解析 JSON 字符串/字节数组或对象树）。
     */
    fun toMaskedPayloadNode(value: Any?): Any? = when (value) {
        null -> null
        is String -> {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) "" else parseMaskedJsonNodeOrNull(trimmed) ?: maskRawJsonText(collapseNewlines(trimmed))
        }
        is ByteArray -> {
            if (value.isEmpty()) {
                EMPTY_VALUE
            } else {
                val decoded = String(value, StandardCharsets.UTF_8).trim()
                if (decoded.isEmpty()) {
                    EMPTY_VALUE
                } else {
                    parseMaskedJsonNodeOrNull(decoded) ?: maskRawJsonText(collapseNewlines(decoded))
                }
            }
        }
        else -> runCatching {
            maskJsonNode(objectMapper.valueToTree(value))
        }.getOrElse {
            collapseNewlines(value.toString())
        }
    }

    private fun parseMaskedJsonNodeOrNull(raw: String): JsonNode? {
        if (!looksLikeJson(raw)) return null
        return runCatching {
            val tree = objectMapper.readTree(raw)
            if (tree != null && !tree.isMissingNode) maskJsonNode(tree) else null
        }.getOrNull()
    }

    fun sanitizeMessage(message: String?): String {
        if (message.isNullOrBlank()) return EMPTY_VALUE
        val collapsed = collapseNewlines(message.trim())
        return if (collapsed.length <= MAX_ERROR_MESSAGE_LENGTH) {
            collapsed
        } else {
            collapsed.substring(0, MAX_ERROR_MESSAGE_LENGTH) + TRUNCATED_SUFFIX
        }
    }

    private fun formatObjectPayload(value: Any): String {
        return try {
            val tree = objectMapper.valueToTree<JsonNode>(value)
            val masked = maskJsonNode(tree)
            objectMapper.writeValueAsString(masked)
        } catch (_: Exception) {
            collapseNewlines(value.toString())
        }
    }

    private fun formatJsonOrMaskRaw(raw: String): String {
        if (looksLikeJson(raw)) {
            val parsed = runCatching {
                val tree = objectMapper.readTree(raw)
                if (tree != null && !tree.isMissingNode) {
                    objectMapper.writeValueAsString(maskJsonNode(tree))
                } else {
                    null
                }
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return maskRawJsonText(collapseNewlines(raw))
    }

    private fun maskJsonNode(node: JsonNode): JsonNode {
        if (node.isObject) {
            val copy = objectMapper.createObjectNode()
            val fields = node.fields()
            while (fields.hasNext()) {
                val (key, child) = fields.next()
                if (isSensitiveKey(key) && !child.isNull) {
                    copy.put(key, MASK_VALUE)
                } else {
                    copy.set<JsonNode>(key, maskJsonNode(child))
                }
            }
            return copy
        }
        if (node.isArray) {
            val copy = objectMapper.createArrayNode()
            for (item in node) {
                copy.add(maskJsonNode(item))
            }
            return copy
        }
        return node
    }

    private fun maskRawJsonText(text: String): String {
        var result = text
        for ((quotedPattern, primitivePattern) in sensitiveJsonFieldPatterns) {
            result = quotedPattern.replace(result, "\"$1\":\"$MASK_VALUE\"")
            result = primitivePattern.replace(result, "\"$1\":\"$MASK_VALUE\"")
        }
        return result
    }

    private fun maskFormUrlEncoded(raw: String): String {
        return raw.split("&").joinToString("&") { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) {
                pair
            } else {
                val rawKey = pair.substring(0, idx)
                val decodedKey = runCatching {
                    URLDecoder.decode(rawKey, StandardCharsets.UTF_8)
                }.getOrDefault(rawKey)
                if (isSensitiveKey(decodedKey)) "$rawKey=$MASK_VALUE" else pair
            }
        }
    }

    private fun isSensitiveKey(key: String?): Boolean =
        !key.isNullOrBlank() && key.trim().lowercase(Locale.ROOT) in sensitiveKeys

    private fun truncate(text: String, forceTruncatedSuffix: Boolean = false): String {
        val maxLen = properties.maxPayloadLength
        if (maxLen <= 0) {
            return if (text.isEmpty() && !forceTruncatedSuffix) "" else TRUNCATED_SUFFIX
        }
        if (text.length > maxLen) {
            return text.substring(0, maxLen) + TRUNCATED_SUFFIX
        }
        return if (forceTruncatedSuffix && !text.endsWith(TRUNCATED_SUFFIX)) {
            text + TRUNCATED_SUFFIX
        } else {
            text
        }
    }

    companion object {
        const val EMPTY_VALUE = "-"
        const val MASK_VALUE = "***"
        const val MULTIPART_OMITTED = "<multipart omitted>"
        const val BINARY_OMITTED = "<binary omitted>"
        const val TRUNCATED_SUFFIX = "...(truncated)"
        private const val MAX_ERROR_MESSAGE_LENGTH = 512

        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

        fun fallbackObjectMapper(): ObjectMapper =
            jacksonObjectMapper()
                .findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

        fun isMultipartOrBinary(contentType: String?): Boolean =
            isMultipartContentType(contentType) || isBinaryContentType(contentType)

        fun isMultipartContentType(contentType: String?): Boolean {
            val mime = normalizeMimeType(contentType) ?: return false
            return mime.startsWith("multipart/")
        }

        fun isBinaryContentType(contentType: String?): Boolean {
            val mime = normalizeMimeType(contentType) ?: return false
            return mime == "application/octet-stream" ||
                mime.startsWith("image/") ||
                mime.startsWith("video/") ||
                mime.startsWith("audio/") ||
                mime == "application/pdf" ||
                mime == "application/zip" ||
                mime == "application/gzip" ||
                mime == "application/x-gzip" ||
                mime.startsWith("application/vnd.")
        }

        private fun isFormUrlEncoded(contentType: String?): Boolean =
            normalizeMimeType(contentType) == "application/x-www-form-urlencoded"

        private fun isJsonContentType(contentType: String?): Boolean {
            val mime = normalizeMimeType(contentType) ?: return false
            return mime == "application/json" || mime.endsWith("+json")
        }

        private fun normalizeMimeType(contentType: String?): String? =
            contentType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }

        private fun looksLikeJson(raw: String): Boolean =
            (raw.startsWith("{") && raw.endsWith("}")) ||
                (raw.startsWith("[") && raw.endsWith("]")) ||
                raw.startsWith("{") ||
                raw.startsWith("[")

        private fun resolveCharset(encoding: String?): Charset {
            if (encoding.isNullOrBlank()) return StandardCharsets.UTF_8
            return runCatching { Charset.forName(encoding) }.getOrDefault(StandardCharsets.UTF_8)
        }

        private fun collapseNewlines(text: String): String =
            text.replace('\r', ' ').replace('\n', ' ')
    }
}

/**
 * Kafka Topic 排除匹配器，支持精确名称与 Ant 通配符（如 `*-dlt`、`internal.*`）。
 */
class TopicExclusionMatcher(patterns: List<String>) {
    private val pathMatcher = AntPathMatcher()
    private val normalizedPatterns: List<String> = patterns
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()

    fun isExcluded(topic: String?): Boolean {
        if (topic.isNullOrBlank() || normalizedPatterns.isEmpty()) return false
        return normalizedPatterns.any { pattern -> pathMatcher.match(pattern, topic) }
    }
}
