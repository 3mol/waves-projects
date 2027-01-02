package cc.miaooo.waves.gateway.ops

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import cc.miaooo.waves.gateway.security.GatewayAuthProperties
import cc.miaooo.waves.gateway.security.SessionResolver
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import java.util.Optional

/**
 * 聚合暴露所有已启用 Outbox/DLT 的下游服务与 Topic 元数据。
 *
 * 注意：`WavesGatewayAuthFilter` 仅作用于 Gateway 转发路由，不会拦截本地 WebFlux `@RestController`，
 * 因此此处显式执行与网关过滤器一致的会话/内部凭证认证以及 ADMIN 角色校验。
 */
@RestController
class EventOpsCatalogController(
    private val authProperties: GatewayAuthProperties,
    private val sessionResolver: SessionResolver,
    private val catalogService: EventOpsCatalogService,
) {

    @GetMapping("/api/ops/events/catalog")
    fun catalog(exchange: ServerWebExchange): Mono<ResponseEntity<ResponseDto<EventOpsCatalog>>> {
        if (!authProperties.enabled) {
            return catalogService.fetchCatalog()
                .map { ResponseEntity.ok(ResponseDto.success(it)) }
        }

        val incomingInternalToken = exchange.request.headers.getFirst(AuthHeaders.HEADER_INTERNAL_TOKEN)
        if (!incomingInternalToken.isNullOrBlank()) {
            val internalPrincipal = WavesAuthTokenCodec.verify(incomingInternalToken, authProperties.internalSecret)
            if (internalPrincipal == null || !internalPrincipal.isInternalService()) {
                return Mono.just(errorResponse(HttpStatus.UNAUTHORIZED, "无效或过期的内部服务凭证"))
            }
            return catalogService.fetchCatalog()
                .map { ResponseEntity.ok(ResponseDto.success(it)) }
        }

        val token = extractToken(exchange)
        if (token.isNullOrBlank()) {
            return Mono.just(errorResponse(HttpStatus.UNAUTHORIZED, "未登录或会话已失效"))
        }

        return sessionResolver.resolve(token)
            .map { Optional.of(it) }
            .defaultIfEmpty(Optional.empty())
            .flatMap { opt ->
                if (opt.isEmpty) {
                    Mono.just(errorResponse(HttpStatus.UNAUTHORIZED, "未登录或会话已失效"))
                } else if (!opt.get().isAdmin()) {
                    Mono.just(errorResponse(HttpStatus.FORBIDDEN, "无权执行此操作: 需要角色 [ADMIN]"))
                } else {
                    catalogService.fetchCatalog()
                        .map { ResponseEntity.ok(ResponseDto.success(it)) }
                }
            }
    }

    private fun extractToken(exchange: ServerWebExchange): String? {
        val authHeader = exchange.request.headers.getFirst(HttpHeaders.AUTHORIZATION)
        if (!authHeader.isNullOrBlank() && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            return authHeader.substring(7).trim().takeIf { it.isNotEmpty() }
        }
        return exchange.request.cookies.getFirst(AuthHeaders.COOKIE_SESSION)?.value
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun errorResponse(status: HttpStatus, message: String): ResponseEntity<ResponseDto<EventOpsCatalog>> =
        ResponseEntity.status(status).body(ResponseDto.error(status.value(), message))
}
