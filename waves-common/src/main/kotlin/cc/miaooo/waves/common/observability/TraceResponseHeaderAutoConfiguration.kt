package cc.miaooo.waves.common.observability

import io.micrometer.tracing.Tracer
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 为 Servlet 服务响应统一回写 `X-Trace-Id` 响应头，便于客户端排障与跨服务追踪串联。
 * 不改动 `ResponseDto` JSON 体，保持与前端严格 Zod schema 兼容。
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(
    name = [
        "jakarta.servlet.Filter",
        "org.springframework.web.filter.OncePerRequestFilter",
        "io.micrometer.tracing.Tracer",
    ],
)
class TraceResponseHeaderAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(Tracer::class, OncePerRequestFilter::class)
    class ServletTraceHeaderConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = ["wavesTraceResponseHeaderFilterRegistration"])
        fun wavesTraceResponseHeaderFilterRegistration(
            tracerProvider: ObjectProvider<Tracer>,
        ): FilterRegistrationBean<TraceResponseHeaderFilter> =
            FilterRegistrationBean(TraceResponseHeaderFilter(tracerProvider)).apply {
                // 晚于 ServerHttpObservationFilter (HIGHEST_PRECEDENCE + 1)，早于 AuthContextFilter (HIGHEST_PRECEDENCE + 20)
                order = Ordered.HIGHEST_PRECEDENCE + 5
                addUrlPatterns("/*")
            }
    }
}

class TraceResponseHeaderFilter(
    private val tracerProvider: ObjectProvider<Tracer>,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val traceId = tracerProvider.ifAvailable?.currentSpan()?.context()?.traceId()
        if (!traceId.isNullOrBlank() && !response.containsHeader(TRACE_ID_HEADER)) {
            response.setHeader(TRACE_ID_HEADER, traceId)
        }
        filterChain.doFilter(request, response)
    }

    companion object {
        const val TRACE_ID_HEADER = "X-Trace-Id"
    }
}
