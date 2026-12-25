package cc.miaooo.waves.logging.config

import cc.miaooo.waves.logging.http.HttpBodyCachingFilter
import cc.miaooo.waves.logging.http.HttpLoggingExceptionRecorder
import cc.miaooo.waves.logging.http.HttpRequestLoggingInterceptor
import cc.miaooo.waves.logging.kafka.KafkaListenerLoggingContainerFactoryPostProcessor
import cc.miaooo.waves.logging.support.HttpPathExclusionMatcher
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints
import org.springframework.core.Ordered
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.time.Clock

/**
 * 入口日志自动配置：
 * - Servlet Web 应用自动装配 HTTP 请求参数/请求体/路径/请求时间/耗时/异常日志；
 * - 存在 Spring Kafka 时自动装配 Kafka Listener 消费参数/载荷/时间/耗时/异常日志；
 * - 均以目标 Controller / Listener 类自身作为 Logger，starter 自身不作为入口日志打印类。
 */
@AutoConfiguration
@EnableConfigurationProperties(WavesLoggingProperties::class)
@ImportRuntimeHints(WavesLoggingRuntimeHints::class)
@ConditionalOnProperty(prefix = "waves.logging", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class WavesLoggingAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(
        name = [
            "jakarta.servlet.Filter",
            "org.springframework.web.filter.OncePerRequestFilter",
            "org.springframework.web.servlet.HandlerInterceptor",
            "org.springframework.web.servlet.config.annotation.WebMvcConfigurer",
        ],
    )
    @ConditionalOnProperty(prefix = "waves.logging.http", name = ["enabled"], havingValue = "true", matchIfMissing = true)
    class HttpLoggingConfiguration {

        @Bean
        @ConditionalOnMissingBean(HttpPathExclusionMatcher::class)
        fun wavesHttpLoggingPathExclusionMatcher(
            properties: WavesLoggingProperties,
            @Value("\${management.endpoints.web.base-path:${HttpPathExclusionMatcher.DEFAULT_ACTUATOR_BASE_PATH}}")
            actuatorBasePath: String,
        ): HttpPathExclusionMatcher = HttpPathExclusionMatcher(properties.http, actuatorBasePath)

        @Bean
        @ConditionalOnMissingBean(name = ["wavesHttpLoggingPayloadFormatter"])
        fun wavesHttpLoggingPayloadFormatter(
            properties: WavesLoggingProperties,
            objectMapperProvider: ObjectProvider<ObjectMapper>,
        ): LogPayloadFormatter = LogPayloadFormatter(
            objectMapper = objectMapperProvider.getIfAvailable { LogPayloadFormatter.fallbackObjectMapper() },
            properties = properties,
        )

        @Bean
        @ConditionalOnMissingBean(name = ["wavesHttpBodyCachingFilterRegistration"])
        fun wavesHttpBodyCachingFilterRegistration(
            properties: WavesLoggingProperties,
            pathMatcher: HttpPathExclusionMatcher,
        ): FilterRegistrationBean<HttpBodyCachingFilter> =
            FilterRegistrationBean(HttpBodyCachingFilter(properties, pathMatcher)).apply {
                // 晚于 TraceResponseHeaderFilter (+5)，早于 AuthContextFilter (+20)
                order = Ordered.HIGHEST_PRECEDENCE + 10
                addUrlPatterns("/*")
            }

        @Bean
        @ConditionalOnMissingBean(HttpLoggingExceptionRecorder::class)
        fun wavesHttpLoggingExceptionRecorder(): HttpLoggingExceptionRecorder = HttpLoggingExceptionRecorder()

        @Bean
        @ConditionalOnMissingBean(HttpRequestLoggingInterceptor::class)
        fun wavesHttpRequestLoggingInterceptor(
            properties: WavesLoggingProperties,
            pathMatcher: HttpPathExclusionMatcher,
            wavesHttpLoggingPayloadFormatter: LogPayloadFormatter,
            clockProvider: ObjectProvider<Clock>,
        ): HttpRequestLoggingInterceptor = HttpRequestLoggingInterceptor(
            properties = properties,
            pathMatcher = pathMatcher,
            formatter = wavesHttpLoggingPayloadFormatter,
            clock = clockProvider.getIfAvailable { Clock.systemDefaultZone() },
        )

        @Bean
        @ConditionalOnMissingBean(name = ["wavesHttpLoggingWebMvcConfigurer"])
        fun wavesHttpLoggingWebMvcConfigurer(
            interceptor: HttpRequestLoggingInterceptor,
            exceptionRecorder: HttpLoggingExceptionRecorder,
        ): WebMvcConfigurer = object : WebMvcConfigurer {
            override fun addInterceptors(registry: InterceptorRegistry) {
                registry.addInterceptor(interceptor)
                    .addPathPatterns("/**")
                    .order(Ordered.HIGHEST_PRECEDENCE)
            }

            override fun extendHandlerExceptionResolvers(resolvers: MutableList<HandlerExceptionResolver>) {
                if (resolvers.none { it === exceptionRecorder }) {
                    resolvers.add(0, exceptionRecorder)
                }
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(
        name = [
            "org.springframework.kafka.config.AbstractKafkaListenerContainerFactory",
            "org.springframework.kafka.listener.RecordInterceptor",
        ],
    )
    @ConditionalOnProperty(prefix = "waves.logging.kafka", name = ["enabled"], havingValue = "true", matchIfMissing = true)
    class KafkaLoggingConfiguration {

        companion object {
            @Bean
            @JvmStatic
            @ConditionalOnMissingBean(KafkaListenerLoggingContainerFactoryPostProcessor::class)
            fun wavesKafkaListenerLoggingContainerFactoryPostProcessor(
                propertiesProvider: ObjectProvider<WavesLoggingProperties>,
                objectMapperProvider: ObjectProvider<ObjectMapper>,
                clockProvider: ObjectProvider<Clock>,
            ): KafkaListenerLoggingContainerFactoryPostProcessor =
                KafkaListenerLoggingContainerFactoryPostProcessor(
                    propertiesProvider = propertiesProvider,
                    objectMapperProvider = objectMapperProvider,
                    clockProvider = clockProvider,
                )
        }
    }
}
