package cc.miaooo.waves.goods.util

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders

/**
 * 统一解析站内素材相对路径（如 `/storage/waves-dev-public/...` 或 `/api/base/assets/...`）
 * 为带当前访问入口域名的完整 `http(s)://` URL。
 */
object AssetUrlResolver {

    fun extractRequestOrigin(request: HttpServletRequest?): String? {
        if (request == null) return null
        val proto = request.getHeader("X-Forwarded-Proto")
            ?.substringBefore(',')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: request.scheme
        val host = request.getHeader("X-Forwarded-Host")
            ?.substringBefore(',')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: request.getHeader(HttpHeaders.HOST)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: return null
        return "$proto://$host"
    }

    fun isRelativeAssetPath(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("/") && !trimmed.startsWith("//") && trimmed.none { it.isWhitespace() }
    }

    fun resolveToAbsoluteUrl(url: String, origin: String?): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val cleanOrigin = origin?.trim()?.trimEnd('/').orEmpty()
        if (isRelativeAssetPath(trimmed) && cleanOrigin.isNotEmpty()) {
            return "$cleanOrigin$trimmed"
        }
        return trimmed
    }

    fun resolveCommaSeparatedUrls(raw: String, origin: String?): String =
        raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(",") { resolveToAbsoluteUrl(it, origin) }
}
