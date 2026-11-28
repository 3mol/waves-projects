package cc.miaooo.waves.common.observability

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationPredicate
import io.micrometer.observation.transport.RequestReplyReceiverContext
import io.micrometer.tracing.Span
import io.micrometer.tracing.TraceContext
import io.micrometer.tracing.Tracer
import io.micrometer.tracing.exporter.FinishedSpan
import io.micrometer.tracing.exporter.SpanExportingPredicate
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
import org.springframework.http.HttpRequest
import org.springframework.mock.env.MockEnvironment
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.net.URI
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

    @Test
    fun `isActuatorPath matches exact actuator base and subpaths only`() {
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/actuator")).isTrue()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/actuator/")).isTrue()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/actuator/health")).isTrue()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/actuator/health/liveness")).isTrue()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/actuator/prometheus")).isTrue()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/actuator/info?k=v")).isTrue()
        assertThat(
            WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath(
                "http://waves-order:8082/actuator/prometheus",
            ),
        ).isTrue()

        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/api/sku")).isFalse()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/api/ops/waves-order/dlt")).isFalse()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/actuator-custom")).isFalse()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("")).isFalse()
        assertThat(WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath(null)).isFalse()

        assertThat(
            WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/manage/health", "/manage"),
        ).isTrue()
        assertThat(
            WavesActuatorTracingExclusionAutoConfiguration.isActuatorPath("/api/sku", "/"),
        ).isFalse()
    }

    @Test
    fun `servlet observation exclusion predicate skips actuator endpoints`() {
        WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WavesActuatorTracingExclusionAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).hasBean("wavesServletActuatorObservationPredicate")
                assertThat(context).hasBean("wavesActuatorSpanExportingPredicate")
                assertThat(context).doesNotHaveBean("wavesReactiveActuatorObservationPredicate")

                val predicate = context.getBean(
                    "wavesServletActuatorObservationPredicate",
                    ObservationPredicate::class.java,
                )
                assertThat(predicate.test("http.server.requests", servletContext("/actuator/health"))).isFalse()
                assertThat(predicate.test("http.server.requests", servletContext("/actuator/prometheus"))).isFalse()
                assertThat(predicate.test("http.server.requests", servletContext("/api/order"))).isTrue()
                assertThat(predicate.test("kafka.producer", Observation.Context())).isTrue()
            }
    }

    @Test
    fun `reactive observation exclusion predicate skips actuator endpoints`() {
        val predicate = WavesActuatorTracingExclusionAutoConfiguration
            .ReactiveActuatorObservationExclusionConfiguration()
            .wavesReactiveActuatorObservationPredicate("/actuator")

        assertThat(predicate.test("http.server.requests", reactiveContext("/actuator/health"))).isFalse()
        assertThat(predicate.test("http.server.requests", reactiveContext("/actuator/prometheus"))).isFalse()
        assertThat(predicate.test("http.server.requests", reactiveContext("/api/sku"))).isTrue()
    }

    @Test
    fun `span exporting predicate drops actuator spans and respects custom base path`() {
        WebApplicationContextRunner()
            .withPropertyValues("management.endpoints.web.base-path=/manage")
            .withConfiguration(AutoConfigurations.of(WavesActuatorTracingExclusionAutoConfiguration::class.java))
            .run { context ->
                val exporterPredicate = context.getBean(
                    "wavesActuatorSpanExportingPredicate",
                    SpanExportingPredicate::class.java,
                )
                assertThat(exporterPredicate.isExportable(spanWithTags(mapOf("uri" to "/manage/prometheus"))))
                    .isFalse()
                assertThat(exporterPredicate.isExportable(spanWithTags(mapOf("http.url" to "/manage/health"))))
                    .isFalse()
                assertThat(exporterPredicate.isExportable(spanWithTags(mapOf("url.path" to "/manage/info"))))
                    .isFalse()
                assertThat(exporterPredicate.isExportable(spanWithTags(mapOf("http.route" to "/manage"))))
                    .isFalse()
                assertThat(exporterPredicate.isExportable(spanWithTags(mapOf("uri" to "/api/order"))))
                    .isTrue()
            }
    }

    private fun servletContext(uri: String): RequestReplyReceiverContext<jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse> =
        RequestReplyReceiverContext<jakarta.servlet.http.HttpServletRequest, jakarta.servlet.http.HttpServletResponse> { _, _ -> null }
            .apply { setCarrier(MockHttpServletRequest("GET", uri)) }

    private fun reactiveContext(uri: String): RequestReplyReceiverContext<HttpRequest, Any> {
        val request = mock(HttpRequest::class.java)
        `when`(request.uri).thenReturn(URI.create(uri))
        return RequestReplyReceiverContext<HttpRequest, Any> { _, _ -> null }
            .apply { setCarrier(request) }
    }

    private fun spanWithTags(tags: Map<String, String>): FinishedSpan =
        mock(FinishedSpan::class.java).also {
            `when`(it.tags).thenReturn(tags)
        }

    private fun <T : Any> fixedProvider(value: T?): ObjectProvider<T> = object : ObjectProvider<T> {
        override fun getObject(): T = value ?: throw IllegalStateException("missing")
        override fun getObject(vararg args: Any): T = getObject()
        override fun getIfAvailable(): T? = value
        override fun getIfAvailable(defaultSupplier: Supplier<T>): T = value ?: defaultSupplier.get()
        override fun getIfUnique(): T? = value
    }
}
