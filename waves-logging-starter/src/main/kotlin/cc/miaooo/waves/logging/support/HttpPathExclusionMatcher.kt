package cc.miaooo.waves.logging.support

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import jakarta.servlet.http.HttpServletRequest
import org.springframework.util.AntPathMatcher

/**
 * HTTP 请求路径排除匹配器，合并默认/自定义排除规则及动态 Actuator 基路径。
 */
class HttpPathExclusionMatcher(
    properties: WavesLoggingProperties.HttpLoggingProperties,
    actuatorBasePath: String? = DEFAULT_ACTUATOR_BASE_PATH,
) {
    private val pathMatcher = AntPathMatcher()
    private val patterns: List<String>

    init {
        val merged = mutableListOf<String>()
        merged.addAll(properties.excludePaths)
        merged.addAll(properties.additionalExcludePaths)
        if (properties.excludeActuator) {
            normalizeBasePath(actuatorBasePath)?.let { base ->
                merged.add(base)
                merged.add("$base/**")
            }
        }
        patterns = merged.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
    }

    fun isExcluded(rawPath: String?): Boolean {
        if (rawPath.isNullOrBlank()) return false
        val path = rawPath.substringBefore('?').substringBefore('#').trim()
        if (path.isEmpty()) return false
        return patterns.any { pattern -> pathMatcher.match(pattern, path) }
    }

    companion object {
        const val DEFAULT_ACTUATOR_BASE_PATH = "/actuator"

        fun resolveRequestPath(request: HttpServletRequest): String {
            val uri = request.requestURI.orEmpty()
            val ctx = request.contextPath.orEmpty()
            val stripped = if (ctx.isNotEmpty() && uri.startsWith(ctx)) uri.removePrefix(ctx) else uri
            return stripped.ifEmpty { request.servletPath.orEmpty() }
        }

        internal fun normalizeBasePath(basePath: String?): String? {
            val trimmed = basePath?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed == "/") return null
            val withLeading = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            val normalized = withLeading.trimEnd('/')
            return normalized.takeIf { it.isNotEmpty() }
        }
    }
}
