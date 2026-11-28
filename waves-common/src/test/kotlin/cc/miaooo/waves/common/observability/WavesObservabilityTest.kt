package cc.miaooo.waves.common.observability

import io.micrometer.tracing.Span
import io.micrometer.tracing.TraceContext
import io.micrometer.tracing.Tracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.SpringApplication
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner
import org.springframework.boot.test.context.runner.WebApplicationContextRunner
import org.springframework.core.env.MapPropertySource
import org.springframework.mock.env.MockEnvironment
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.util.function.Supplier

class WavesObservabilityTest {

    @Test
    fun `environment post processor provides observability defaults and lets higher precedence sources win`() {
        val env = MockEnvironment()
        env.propertySources.addFirst(
            MapPropertySource(
                "custom",
                mapOf(
                    "management.otlp.tracing.export.enabled" to "true",
                    "spring.application.name" to "waves-order",
                ),
            ),
        )

        val processor = WavesObservabilityEnvironmentPostProcessor()
        processor.postProcessEnvironment(env, SpringApplication(WavesObservabilityTest::class.java))
        // 幂等重入
        processor.postProcessEnvironment(env, SpringApplication(WavesObservabilityTest::class.java))

        assertThat(env.getProperty("management.tracing.enabled")).isEqualTo("true")
        assertThat(env.getProperty("management.tracing.sampling.probability")).isEqualTo("1.0")
        assertThat(env.getProperty("management.otlp.tracing.export.enabled")).isEqualTo("true")
        assertThat(env.getProperty("spring.reactor.context-propagation")).isEqualTo("auto")
        assertThat(env.getProperty("spring.kafka.template.observation-enabled")).isEqualTo("true")
        assertThat(env.getProperty("spring.kafka.listener.observation-enabled")).isEqualTo("true")
        assertThat(env.getProperty("management.metrics.distribution.percentiles-histogram.http.server.requests"))
            .isEqualTo("true")
        assertThat(env.getProperty("logging.pattern.correlation")).contains("%X{traceId:-}")
        assertThat(env.getProperty("logging.structured.json.add.service")).isEqualTo("waves-order")
    }

    @Test
    fun `environment post processor disables OTLP export by default when not overridden`() {
        val env = MockEnvironment()
        WavesObservabilityEnvironmentPostProcessor().postProcessEnvironment(
            env,
            SpringApplication(WavesObservabilityTest::class.java),
        )

        assertThat(env.getProperty("management.otlp.tracing.export.enabled")).isEqualTo("false")
        assertThat(env.getProperty("logging.structured.json.add.service")).isEqualTo("waves")
    }

    @Test
    fun `trace response header filter writes X-Trace-Id from active span`() {
        val tracer = mock(Tracer::class.java)
        val span = mock(Span::class.java)
        val ctx = mock(TraceContext::class.java)
        `when`(ctx.traceId()).thenReturn("0123456789abcdef0123456789abcdef")
        `when`(span.context()).thenReturn(ctx)
        `when`(tracer.currentSpan()).thenReturn(span)

        val provider = fixedProvider(tracer)
        val filter = TraceResponseHeaderFilter(provider)

        val req = MockHttpServletRequest("GET", "/api/goods")
        val res = MockHttpServletResponse()
        filter.doFilter(req, res, MockFilterChain())

        assertThat(res.getHeader(TraceResponseHeaderFilter.TRACE_ID_HEADER))
            .isEqualTo("0123456789abcdef0123456789abcdef")
    }

    @Test
    fun `trace response header filter skips when no active span`() {
        val tracer = mock(Tracer::class.java)
        `when`(tracer.currentSpan()).thenReturn(null)
        val filter = TraceResponseHeaderFilter(fixedProvider(tracer))

        val req = MockHttpServletRequest("GET", "/api/goods")
        val res = MockHttpServletResponse()
        filter.doFilter(req, res, MockFilterChain())

        assertThat(res.getHeader(TraceResponseHeaderFilter.TRACE_ID_HEADER)).isNull()
    }

    @Test
    fun `auto configuration activates only for servlet web apps`() {
        WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TraceResponseHeaderAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).hasBean("wavesTraceResponseHeaderFilterRegistration")
            }

        ReactiveWebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TraceResponseHeaderAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesTraceResponseHeaderFilterRegistration")
            }
    }

    private fun <T : Any> fixedProvider(value: T?): ObjectProvider<T> = object : ObjectProvider<T> {
        override fun getObject(): T = value ?: throw IllegalStateException("missing")
        override fun getObject(vararg args: Any): T = getObject()
        override fun getIfAvailable(): T? = value
        override fun getIfAvailable(defaultSupplier: Supplier<T>): T = value ?: defaultSupplier.get()
        override fun getIfUnique(): T? = value
    }
}
