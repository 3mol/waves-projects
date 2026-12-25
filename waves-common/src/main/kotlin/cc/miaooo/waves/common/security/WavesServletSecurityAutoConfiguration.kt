package cc.miaooo.waves.common.security

import cc.miaooo.waves.common.dto.ResponseDto
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.beans.factory.BeanFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ImportRuntimeHints
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = ["jakarta.servlet.Filter", "org.springframework.web.filter.OncePerRequestFilter"])
@EnableConfigurationProperties(WavesAuthProperties::class)
@ImportRuntimeHints(WavesCommonRuntimeHints::class)
class WavesServletSecurityAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["jakarta.servlet.Filter", "org.springframework.web.filter.OncePerRequestFilter"])
    class ServletFilterConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = ["wavesAuthContextFilterRegistration"])
        fun wavesAuthContextFilterRegistration(
            properties: WavesAuthProperties,
            objectMapperProvider: ObjectProvider<ObjectMapper>,
        ): FilterRegistrationBean<AuthContextFilter> {
            val mapper = objectMapperProvider.getIfAvailable { jacksonObjectMapper() }
            return FilterRegistrationBean(AuthContextFilter(properties, mapper)).apply {
                order = Ordered.HIGHEST_PRECEDENCE + 20
                addUrlPatterns("/*")
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebMvcConfigurer::class, RequestMappingHandlerMapping::class)
    class MvcSecurityConfiguration {

        @Bean
        @ConditionalOnMissingBean(PermissionInterceptor::class)
        fun wavesPermissionInterceptor(properties: WavesAuthProperties): PermissionInterceptor =
            PermissionInterceptor(properties)

        @Bean
        @ConditionalOnMissingBean(name = ["wavesPermissionWebMvcConfigurer"])
        fun wavesPermissionWebMvcConfigurer(interceptor: PermissionInterceptor): WebMvcConfigurer =
            object : WebMvcConfigurer {
                override fun addInterceptors(registry: InterceptorRegistry) {
                    registry.addInterceptor(interceptor).addPathPatterns("/**")
                }
            }

        @Bean
        @ConditionalOnMissingBean(PermissionReporter::class)
        fun wavesPermissionReporter(
            properties: WavesAuthProperties,
            @Value("\${spring.application.name:unknown-service}") serviceName: String,
            beanFactory: BeanFactory,
            handlerMappingsProvider: ObjectProvider<RequestMappingHandlerMapping>,
            providersProvider: ObjectProvider<BasePermissionProvider>,
            objectMapperProvider: ObjectProvider<ObjectMapper>,
        ): PermissionReporter = PermissionReporter(
            properties = properties,
            serviceName = serviceName,
            beanFactory = beanFactory,
            handlerMappingsProvider = handlerMappingsProvider,
            providersProvider = providersProvider,
            objectMapperProvider = objectMapperProvider,
        )
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["feign.RequestInterceptor"])
    class FeignAuthConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = ["wavesFeignAuthInterceptor"])
        fun wavesFeignAuthInterceptor(
            properties: WavesAuthProperties,
            @Value("\${spring.application.name:unknown-service}") serviceName: String,
        ): WavesFeignAuthInterceptor = WavesFeignAuthInterceptor(properties, serviceName)
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RestControllerAdvice::class)
    class SecurityAdviceConfiguration {

        @Bean
        @ConditionalOnMissingBean(WavesSecurityExceptionHandler::class)
        fun wavesSecurityExceptionHandler(): WavesSecurityExceptionHandler = WavesSecurityExceptionHandler()
    }
}

@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RestControllerAdvice
class WavesSecurityExceptionHandler {

    @ExceptionHandler(WavesUnauthorizedException::class)
    fun handleUnauthorized(e: WavesUnauthorizedException): ResponseEntity<ResponseDto<Nothing>> =
        ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(ResponseDto.error(HttpStatus.UNAUTHORIZED.value(), e.message ?: "未登录或会话已失效"))

    @ExceptionHandler(WavesAccessDeniedException::class)
    fun handleAccessDenied(e: WavesAccessDeniedException): ResponseEntity<ResponseDto<Nothing>> =
        ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(ResponseDto.error(HttpStatus.FORBIDDEN.value(), e.message ?: "无权执行此操作"))
}
