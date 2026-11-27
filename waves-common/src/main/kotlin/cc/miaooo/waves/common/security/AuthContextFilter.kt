package cc.miaooo.waves.common.security

import cc.miaooo.waves.common.dto.ResponseDto
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.util.AntPathMatcher
import org.springframework.web.filter.OncePerRequestFilter
import java.nio.charset.StandardCharsets

/**
 * 下游 Servlet 微服务统一认证上下文解析过滤器：
 * 校验网关透传的 `X-Waves-Auth-Context` 或服务间 `X-Waves-Internal-Token`，
 * 填充 [AuthContextHolder] 并在 finally 中清理。
 */
class AuthContextFilter(
    private val properties: WavesAuthProperties,
    private val objectMapper: ObjectMapper,
) : OncePerRequestFilter() {

    private val pathMatcher = AntPathMatcher()

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val path = resolveRequestPath(request)
        val isInternalPath = properties.internalPaths.any { pathMatcher.match(it, path) }
        val isPublicPath = properties.publicPaths.any { pathMatcher.match(it, path) }

        val internalHeader = request.getHeader(AuthHeaders.HEADER_INTERNAL_TOKEN)
        val authContextHeader = request.getHeader(AuthHeaders.HEADER_AUTH_CONTEXT)

        if (!internalHeader.isNullOrBlank()) {
            val principal = WavesAuthTokenCodec.verify(internalHeader, properties.internalSecret)
            if (principal == null || principal.type != PrincipalType.INTERNAL_SERVICE) {
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "无效或过期的内部服务凭证")
                return
            }
            AuthContextHolder.set(principal, null)
        } else if (!authContextHeader.isNullOrBlank()) {
            val principal = WavesAuthTokenCodec.verify(authContextHeader, properties.internalSecret)
            if (principal == null || principal.type != PrincipalType.USER) {
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "未登录或会话已失效")
                return
            }
            if (isInternalPath) {
                writeError(response, HttpServletResponse.SC_FORBIDDEN, "禁止用户访问内部接口")
                return
            }
            AuthContextHolder.set(principal, authContextHeader)
        } else {
            if (isInternalPath) {
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "缺少内部服务凭证")
                return
            }
            if (properties.enforce && !isPublicPath) {
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "未登录或会话已失效")
                return
            }
        }

        try {
            filterChain.doFilter(request, response)
        } finally {
            AuthContextHolder.clear()
        }
    }

    private fun writeError(response: HttpServletResponse, status: Int, message: String) {
        response.status = status
        response.characterEncoding = StandardCharsets.UTF_8.name()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.writer.write(objectMapper.writeValueAsString(ResponseDto.error<Nothing>(status, message)))
    }

    companion object {
        internal fun resolveRequestPath(request: HttpServletRequest): String {
            val uri = request.requestURI.orEmpty()
            val ctx = request.contextPath.orEmpty()
            val stripped = if (ctx.isNotEmpty() && uri.startsWith(ctx)) uri.removePrefix(ctx) else uri
            return stripped.ifEmpty { request.servletPath.orEmpty() }
        }
    }
}
