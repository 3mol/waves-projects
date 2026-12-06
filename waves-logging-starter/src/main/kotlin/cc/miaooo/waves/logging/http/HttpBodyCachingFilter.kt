package cc.miaooo.waves.logging.http

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.support.HttpPathExclusionMatcher
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.ContentCachingRequestWrapper
import org.springframework.web.util.WebUtils

/**
 * 为符合条件的 HTTP 请求包装 [ContentCachingRequestWrapper]，以便在控制器读取请求体之后
 * 由 [HttpRequestLoggingInterceptor] 安全读取并记录脱敏后的请求体。
 */
class HttpBodyCachingFilter(
    private val properties: WavesLoggingProperties,
    private val pathMatcher: HttpPathExclusionMatcher,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        if (!shouldWrap(request)) {
            filterChain.doFilter(request, response)
            return
        }

        val cacheLimit = computeCacheLimit(properties.maxPayloadLength)
        val wrapped = ContentCachingRequestWrapper(request, cacheLimit)
        wrapped.setAttribute(ATTR_BODY_CACHE_LIMIT, cacheLimit)
        filterChain.doFilter(wrapped, response)
    }

    private fun shouldWrap(request: HttpServletRequest): Boolean {
        if (!properties.http.includeBody) return false
        val path = HttpPathExclusionMatcher.resolveRequestPath(request)
        if (pathMatcher.isExcluded(path)) return false
        if (request is ContentCachingRequestWrapper ||
            WebUtils.getNativeRequest(request, ContentCachingRequestWrapper::class.java) != null
        ) {
            return false
        }
        if (LogPayloadFormatter.isMultipartOrBinary(request.contentType)) return false
        return true
    }

    companion object {
        const val ATTR_BODY_CACHE_LIMIT = "cc.miaooo.waves.logging.http.BODY_CACHE_LIMIT"
        private const val MIN_CACHE_LIMIT = 4096
        private const val MAX_CACHE_LIMIT = 1024 * 1024

        internal fun computeCacheLimit(maxPayloadLength: Int): Int {
            val safeLen = maxPayloadLength.coerceAtLeast(0).toLong()
            return ((safeLen + 1L) * 4L)
                .coerceAtLeast(MIN_CACHE_LIMIT.toLong())
                .coerceAtMost(MAX_CACHE_LIMIT.toLong())
                .toInt()
        }
    }
}
