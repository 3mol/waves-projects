package cc.miaooo.waves.common.observability

import io.micrometer.observation.ObservationPredicate
import io.micrometer.observation.transport.RequestReplyReceiverContext
import io.micrometer.tracing.exporter.SpanExportingPredicate
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpRequest
import java.net.URI

/**
 * 自动排除 Actuator 端点请求（`/actuator` 及其所有子路径，如 `/actuator/health`、`/actuator/prometheus`）
 * 进入链路追踪与 Tempo 导出，避免容器健康检查与 Prometheus 指标抓取产生大量无意义 Trace。
 */
@AutoConfiguration(
    beforeName = [
        "org.springframework.boot.actuate.autoconfigure.observation.ObservationAutoConfiguration",
        "org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryTracingAutoConfiguration",
    ],
)
class WavesActuatorTracingExclusionAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(
        name = [
            "io.micrometer.observation.ObservationPredicate",
            "jakarta.servlet.http.HttpServletRequest",
            "org.springframework.http.server.observation.ServerRequestObservationContext",
        ],
    )
    class ServletActuatorObservationExclusionConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = ["wavesServletActuatorObservationPredicate"])
        fun wavesServletActuatorObservationPredicate(
            @Value("\${management.endpoints.web.base-path:$DEFAULT_ACTUATOR_BASE_PATH}") basePath: String,
        ): ObservationPredicate = ObservationPredicate { _, context ->
            if (context is RequestReplyReceiverContext<*, *>) {
                val carrier = context.carrier
                if (carrier is HttpServletRequest && isActuatorPath(carrier.requestURI, basePath)) {
                    return@ObservationPredicate false
                }
            }
            true
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
    @ConditionalOnClass(
        name = [
            "io.micrometer.observation.ObservationPredicate",
            "org.springframework.http.HttpRequest",
            "org.springframework.http.server.reactive.observation.ServerRequestObservationContext",
        ],
    )
    class ReactiveActuatorObservationExclusionConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = ["wavesReactiveActuatorObservationPredicate"])
        fun wavesReactiveActuatorObservationPredicate(
            @Value("\${management.endpoints.web.base-path:$DEFAULT_ACTUATOR_BASE_PATH}") basePath: String,
        ): ObservationPredicate = ObservationPredicate { _, context ->
            if (context is RequestReplyReceiverContext<*, *>) {
                val carrier = context.carrier
                if (carrier is HttpRequest && isActuatorPath(carrier.uri.rawPath ?: carrier.uri.path, basePath)) {
                    return@ObservationPredicate false
                }
            }
            true
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["io.micrometer.tracing.exporter.SpanExportingPredicate"])
    class SpanExportingActuatorExclusionConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = ["wavesActuatorSpanExportingPredicate"])
        fun wavesActuatorSpanExportingPredicate(
            @Value("\${management.endpoints.web.base-path:$DEFAULT_ACTUATOR_BASE_PATH}") basePath: String,
        ): SpanExportingPredicate = SpanExportingPredicate { span ->
            val tags = span.tags
            SPAN_PATH_TAG_KEYS.none { key -> isActuatorPath(tags[key], basePath) }
        }
    }

    companion object {
        const val DEFAULT_ACTUATOR_BASE_PATH = "/actuator"

        private val SPAN_PATH_TAG_KEYS = listOf("uri", "http.url", "url.path", "http.route")

        internal fun isActuatorPath(rawPath: String?, basePath: String = DEFAULT_ACTUATOR_BASE_PATH): Boolean {
            if (rawPath.isNullOrBlank()) return false
            val normalizedBase = normalizeBasePath(basePath) ?: return false
            val withoutQueryOrFragment = rawPath.trim().substringBefore('?').substringBefore('#')
            val extractedPath = extractPath(withoutQueryOrFragment) ?: return false
            val normalizedPath = if (extractedPath.length > 1) extractedPath.trimEnd('/') else extractedPath
            return normalizedPath == normalizedBase || normalizedPath.startsWith("$normalizedBase/")
        }

        private fun normalizeBasePath(basePath: String): String? {
            val trimmed = basePath.trim()
            if (trimmed.isEmpty() || trimmed == "/") return null
            val withLeading = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
            val normalized = withLeading.trimEnd('/')
            return normalized.takeIf { it.isNotEmpty() }
        }

        private fun extractPath(candidate: String): String? {
            if (candidate.isEmpty()) return null
            if (!candidate.startsWith("http://", ignoreCase = true) &&
                !candidate.startsWith("https://", ignoreCase = true)
            ) {
                return candidate
            }
            return try {
                URI.create(candidate).rawPath?.takeIf { it.isNotEmpty() }
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
