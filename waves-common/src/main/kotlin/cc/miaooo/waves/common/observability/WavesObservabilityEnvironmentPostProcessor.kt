package cc.miaooo.waves.common.observability

import org.springframework.boot.SpringApplication
import org.springframework.boot.env.EnvironmentPostProcessor
import org.springframework.core.Ordered
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource

/**
 * 为全仓所有 Spring Boot 服务注入最低优先级的可观测性默认配置（tracing / 结构化日志模式 /
 * HTTP SLO 直方图桶 / Kafka & Reactor 上下文传播）。
 *
 * 通过 `addLast` 置于属性源末端，任意服务自身的 `application.*`、环境变量、命令行或测试属性均可覆盖。
 */
class WavesObservabilityEnvironmentPostProcessor : EnvironmentPostProcessor, Ordered {

    override fun getOrder(): Int = Ordered.LOWEST_PRECEDENCE

    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        val sources = environment.propertySources
        if (sources.contains(PROPERTY_SOURCE_NAME)) {
            sources.replace(PROPERTY_SOURCE_NAME, MapPropertySource(PROPERTY_SOURCE_NAME, DEFAULTS))
        } else {
            sources.addLast(MapPropertySource(PROPERTY_SOURCE_NAME, DEFAULTS))
        }
    }

    companion object {
        const val PROPERTY_SOURCE_NAME = "wavesObservabilityDefaults"

        val DEFAULTS: Map<String, Any> = mapOf(
            "management.tracing.enabled" to "true",
            "management.tracing.sampling.probability" to "1.0",
            "management.otlp.tracing.export.enabled" to "false",
            "logging.pattern.correlation" to "[%X{traceId:-},%X{spanId:-}] ",
            "spring.reactor.context-propagation" to "auto",
            "spring.kafka.template.observation-enabled" to "true",
            "spring.kafka.listener.observation-enabled" to "true",
            "management.metrics.distribution.percentiles-histogram.http.server.requests" to "true",
            "management.metrics.distribution.slo.http.server.requests" to "50ms,100ms,250ms,500ms,1s,2500ms,5s",
            "logging.structured.json.add.service" to "\${spring.application.name:waves}",
        )
    }
}
