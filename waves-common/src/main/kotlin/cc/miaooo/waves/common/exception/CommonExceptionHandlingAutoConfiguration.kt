package cc.miaooo.waves.common.exception

import feign.FeignException
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 统一异常处理的 auto-configuration，注册方式与 waves-eventing 的
 * `EventingAutoConfiguration` 相同：通过
 * `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 自动加载，
 * 业务服务无需 `@Import` 或组件扫描。
 *
 * 守卫条件：
 * - `@ConditionalOnWebApplication(SERVLET)`：仅在 Servlet Web 应用注册；
 *   waves-gateway 是 WebFlux（reactive），`MethodArgumentNotValidException`
 *   等 MVC 异常类型在那里本就不会抛出
 * - `@ConditionalOnClass(RestControllerAdvice)`：防御性确认 spring-web 在类路径上
 *   （waves-common 对 spring-web 是 optional 依赖，由各服务经 spring-boot-starter-web 引入）
 * - Feign 分支收在嵌套配置类中用类级 `@ConditionalOnClass(FeignException)` 守卫：
 *   无 openfeign 的服务（goods / settlement / logistics）类路径上没有 feign-core，
 *   嵌套类不会被解析，[FeignClientExceptionHandler] 也就不会被加载
 * - 乐观锁分支同理用 `@ConditionalOnClass(ObjectOptimisticLockingFailureException)` 守卫
 *   （spring-orm）：当前全部业务服务经 spring-boot-starter-data-jpa 传递引入，
 *   守卫保证未来无 JPA 的使用方不会因缺类注册失败
 *
 * 覆盖方式（优先级从高到低）：
 * 1. 声明自己的 `@RestControllerAdvice` + 更小的 `@Order` 值 → 按异常粒度覆盖
 * 2. 声明同类型 bean → 整体替换（bean 方法上有 `@ConditionalOnMissingBean`）
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(RestControllerAdvice::class)
class CommonExceptionHandlingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(CommonGlobalExceptionHandler::class)
    fun commonGlobalExceptionHandler(
        meterRegistry: ObjectProvider<MeterRegistry>,
    ): CommonGlobalExceptionHandler = CommonGlobalExceptionHandler(meterRegistry.ifAvailable)

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(FeignException::class)
    class FeignExceptionHandlingConfiguration {

        @Bean
        @ConditionalOnMissingBean(FeignClientExceptionHandler::class)
        fun feignClientExceptionHandler(
            meterRegistry: ObjectProvider<MeterRegistry>,
        ): FeignClientExceptionHandler = FeignClientExceptionHandler(meterRegistry.ifAvailable)
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(ObjectOptimisticLockingFailureException::class)
    class OptimisticLockExceptionHandlingConfiguration {

        @Bean
        @ConditionalOnMissingBean(OptimisticLockExceptionHandler::class)
        fun optimisticLockExceptionHandler(): OptimisticLockExceptionHandler = OptimisticLockExceptionHandler()
    }
}
