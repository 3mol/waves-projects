package cc.miaooo.waves.gateway.observability

import cc.miaooo.waves.common.observability.WavesActuatorTracingExclusionAutoConfiguration
import io.micrometer.observation.ObservationPredicate
import io.micrometer.tracing.Span
import io.micrometer.tracing.TraceContext
import io.micrometer.tracing.Tracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.http.server.reactive.MockServerHttpResponse
import org.springframework.mock.web.server.MockServerWebExchange
import reactor.core.publisher.Mono
import java.util.function.Supplier

class TraceResponseHeaderFilterTest {

    @Test
    fun `sets X-Trace-Id header from active tracer span`() {
        val tracer = mock(Tracer::class.java)
        val span = mock(Span::class.java)
        val ctx = mock(TraceContext::class.java)
        `when`(ctx.traceId()).thenReturn("abcdef0123456789abcdef0123456789")
        `when`(span.context()).thenReturn(ctx)
        `when`(tracer.currentSpan()).thenReturn(span)

        val filter = TraceResponseHeaderFilter(fixedProvider(tracer))
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/goods").build())

        filter.filter(exchange, GatewayFilterChain { Mono.empty() }).block()

        assertThat(exchange.response.headers.getFirst(TraceResponseHeaderFilter.TRACE_ID_HEADER))
            .isEqualTo("abcdef0123456789abcdef0123456789")
    }

    @Test
    fun `does not fail when tracer has no active span`() {
        val filter = TraceResponseHeaderFilter(fixedProvider(null))
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/goods").build())

        filter.filter(exchange, GatewayFilterChain { Mono.empty() }).block()

        assertThat(exchange.response.headers.getFirst(TraceResponseHeaderFilter.TRACE_ID_HEADER)).isNull()
    }

    @Test
    fun `actuator tracing exclusion auto configuration activates in reactive gateway and skips actuator paths`() {
        ReactiveWebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WavesActuatorTracingExclusionAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).hasBean("wavesReactiveActuatorObservationPredicate")
                assertThat(context).hasBean("wavesActuatorSpanExportingPredicate")
                assertThat(context).doesNotHaveBean("wavesServletActuatorObservationPredicate")

                val predicate = context.getBean(
                    "wavesReactiveActuatorObservationPredicate",
                    ObservationPredicate::class.java,
                )
                assertThat(predicate.test("http.server.requests", reactiveObservationContext("/actuator/health")))
                    .isFalse()
                assertThat(predicate.test("http.server.requests", reactiveObservationContext("/actuator/prometheus")))
                    .isFalse()
                assertThat(predicate.test("http.server.requests", reactiveObservationContext("/actuator/info")))
                    .isFalse()
                assertThat(predicate.test("http.server.requests", reactiveObservationContext("/api/goods")))
                    .isTrue()
            }
    }

    private fun reactiveObservationContext(path: String): ServerRequestObservationContext =
        ServerRequestObservationContext(
            MockServerHttpRequest.get(path).build(),
            MockServerHttpResponse(),
            mutableMapOf(),
        )

    private fun <T : Any> fixedProvider(value: T?): ObjectProvider<T> = object : ObjectProvider<T> {
        override fun getObject(): T = value ?: throw IllegalStateException("missing")
        override fun getObject(vararg args: Any): T = getObject()
        override fun getIfAvailable(): T? = value
        override fun getIfAvailable(defaultSupplier: Supplier<T>): T = value ?: defaultSupplier.get()
        override fun getIfUnique(): T? = value
    }
}
