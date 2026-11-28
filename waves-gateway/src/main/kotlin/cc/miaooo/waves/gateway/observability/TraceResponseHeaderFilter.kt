package cc.miaooo.waves.gateway.observability

import io.micrometer.tracing.Tracer
import io.micrometer.tracing.handler.TracingObservationHandler
import org.springframework.beans.factory.ObjectProvider
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.cloud.gateway.filter.GlobalFilter
import org.springframework.core.Ordered
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

/**
 * 网关响应统一写入 `X-Trace-Id` 响应头，早于 [cc.miaooo.waves.gateway.security.WavesGatewayAuthFilter]
 * 执行，确保 401/403 拒绝响应与正常转发响应都能携带同一条全链路 traceId。
 */
@Component
class TraceResponseHeaderFilter(
    private val tracerProvider: ObjectProvider<Tracer>,
) : GlobalFilter, Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun filter(exchange: ServerWebExchange, chain: GatewayFilterChain): Mono<Void> {
        val entryTraceId = resolveTraceId(exchange)
        if (!entryTraceId.isNullOrBlank()) {
            exchange.response.headers.set(TRACE_ID_HEADER, entryTraceId)
        }
        exchange.response.beforeCommit {
            val traceId = resolveTraceId(exchange) ?: entryTraceId
            if (!traceId.isNullOrBlank()) {
                exchange.response.headers.set(TRACE_ID_HEADER, traceId)
            }
            Mono.empty()
        }
        return chain.filter(exchange)
    }

    private fun resolveTraceId(exchange: ServerWebExchange): String? {
        val current = tracerProvider.ifAvailable?.currentSpan()?.context()?.traceId()
        if (!current.isNullOrBlank()) {
            return current
        }
        val obsCtx = ServerRequestObservationContext.findCurrent(exchange.attributes).orElse(null)
            ?: return null
        val tracingCtx: TracingObservationHandler.TracingContext =
            obsCtx.get(TracingObservationHandler.TracingContext::class.java) ?: return null
        return tracingCtx.span?.context()?.traceId()
    }

    companion object {
        const val TRACE_ID_HEADER = "X-Trace-Id"
    }
}
