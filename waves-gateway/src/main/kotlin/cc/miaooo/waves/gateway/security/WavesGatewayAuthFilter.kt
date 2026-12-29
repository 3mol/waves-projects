package cc.miaooo.waves.gateway.security

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.cloud.gateway.filter.GlobalFilter
import org.springframework.core.Ordered
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.AntPathMatcher
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import java.nio.charset.StandardCharsets
import java.util.Optional

@Component
class WavesGatewayAuthFilter(
    private val properties: GatewayAuthProperties,
    private val sessionResolver: SessionResolver,
    private val objectMapper: ObjectMapper,
) : GlobalFilter, Ordered {

    private val pathMatcher = AntPathMatcher()

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 10

    override fun filter(exchange: ServerWebExchange, chain: GatewayFilterChain): Mono<Void> {
        val path = exchange.request.path.pathWithinApplication().value()

        if (properties.forbiddenExternalPaths.any { pathMatcher.match(it, path) }) {
            return writeError(exchange, HttpStatus.FORBIDDEN, "禁止外部访问内部接口")
        }

        val incomingInternalToken = exchange.request.headers.getFirst(AuthHeaders.HEADER_INTERNAL_TOKEN)
        val strippedExchange = stripForgedHeaders(exchange)

        if (!incomingInternalToken.isNullOrBlank()) {
            val internalPrincipal = WavesAuthTokenCodec.verify(incomingInternalToken, properties.internalSecret)
            if (internalPrincipal == null || internalPrincipal.type != PrincipalType.INTERNAL_SERVICE) {
                return writeError(strippedExchange, HttpStatus.UNAUTHORIZED, "无效或过期的内部服务凭证")
            }
            val trustedInternal = strippedExchange.mutate()
                .request { builder ->
                    builder.headers { headers ->
                        headers.set(AuthHeaders.HEADER_INTERNAL_TOKEN, incomingInternalToken)
                    }
                }
                .build()
            return chain.filter(trustedInternal)
        }

        if (!properties.enabled || !path.startsWith("/api/") || isWhiteListed(path, strippedExchange.request.method)) {
            return chain.filter(strippedExchange)
        }

        val (token, fromCookie) = extractToken(strippedExchange)
        if (token.isNullOrBlank()) {
            return writeError(strippedExchange, HttpStatus.UNAUTHORIZED, "未登录或会话已失效")
        }

        if (fromCookie && isWriteMethod(strippedExchange.request.method)) {
            val requestedWith = strippedExchange.request.headers.getFirst(AuthHeaders.HEADER_REQUESTED_WITH)
            if (requestedWith != AuthHeaders.REQUESTED_WITH_UI_VALUE) {
                return writeError(strippedExchange, HttpStatus.FORBIDDEN, "缺少安全校验请求头")
            }
        }

        return sessionResolver.resolve(token)
            .map { Optional.of(it) }
            .defaultIfEmpty(Optional.empty())
            .flatMap { opt ->
                if (opt.isEmpty) {
                    writeError(strippedExchange, HttpStatus.UNAUTHORIZED, "未登录或会话已失效")
                } else {
                    val signedContext = WavesAuthTokenCodec.sign(
                        opt.get(),
                        properties.internalSecret,
                        properties.contextTtlSeconds,
                    )
                    val authorizedExchange = strippedExchange.mutate()
                        .request { builder ->
                            builder.headers { headers ->
                                headers.set(AuthHeaders.HEADER_AUTH_CONTEXT, signedContext)
                            }
                        }
                        .build()
                    chain.filter(authorizedExchange)
                }
            }
    }

    private fun stripForgedHeaders(exchange: ServerWebExchange): ServerWebExchange {
        val mutatedRequest = exchange.request.mutate()
            .headers { headers ->
                headers.remove(AuthHeaders.HEADER_AUTH_CONTEXT)
                headers.remove(AuthHeaders.HEADER_INTERNAL_TOKEN)
                val forgedUserKeys = headers.keys.filter { it.startsWith("x-user-", ignoreCase = true) }
                forgedUserKeys.forEach { headers.remove(it) }
            }
            .build()
        return exchange.mutate().request(mutatedRequest).build()
    }

    private fun isWhiteListed(path: String, method: HttpMethod?): Boolean {
        if (properties.whiteListPaths.any { pathMatcher.match(it, path) }) {
            return true
        }
        val isReadMethod = method == HttpMethod.GET || method == HttpMethod.HEAD
        return isReadMethod && properties.publicReadOnlyPaths.any { pathMatcher.match(it, path) }
    }

    private fun isWriteMethod(method: HttpMethod?): Boolean =
        method != null && method !in setOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS)

    private fun extractToken(exchange: ServerWebExchange): Pair<String?, Boolean> {
        val authHeader = exchange.request.headers.getFirst(HttpHeaders.AUTHORIZATION)
        if (!authHeader.isNullOrBlank() && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            return authHeader.substring(7).trim().takeIf { it.isNotEmpty() } to false
        }
        val cookieToken = exchange.request.cookies.getFirst(AuthHeaders.COOKIE_SESSION)?.value
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        return cookieToken to true
    }

    private fun writeError(exchange: ServerWebExchange, status: HttpStatus, message: String): Mono<Void> {
        val response = exchange.response
        response.statusCode = status
        response.headers.contentType = MediaType.APPLICATION_JSON
        val body = objectMapper.writeValueAsString(ResponseDto.error<Nothing>(status.value(), message))
        val buffer = response.bufferFactory().wrap(body.toByteArray(StandardCharsets.UTF_8))
        return response.writeWith(Mono.just(buffer))
    }
}
