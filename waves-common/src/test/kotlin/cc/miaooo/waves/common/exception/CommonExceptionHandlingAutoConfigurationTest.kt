package cc.miaooo.waves.common.exception

import feign.FeignException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.FilteredClassLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.test.context.runner.WebApplicationContextRunner

/**
 * CommonExceptionHandlingAutoConfiguration 注册条件单测：
 * - Servlet Web 应用注册两个处理器；
 * - 类路径没有 feign-core（goods/settlement/logistics）时只注册基础处理器；
 * - 非 Web 应用（waves-gateway 为 WebFlux、clients 为纯库）不注册任何处理器；
 * - 服务声明同类型 bean 时 auto-configuration 退让（@ConditionalOnMissingBean）。
 */
class CommonExceptionHandlingAutoConfigurationTest {

    private val webRunner = WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(CommonExceptionHandlingAutoConfiguration::class.java))

    @Test
    fun `registers both handlers in servlet web application`() {
        webRunner.run { context ->
            assertThat(context).hasSingleBean(CommonGlobalExceptionHandler::class.java)
            assertThat(context).hasSingleBean(FeignClientExceptionHandler::class.java)
        }
    }

    @Test
    fun `skips feign handler when feign-core is absent`() {
        webRunner
            .withClassLoader(FilteredClassLoader(FeignException::class.java))
            .run { context ->
                assertThat(context).hasSingleBean(CommonGlobalExceptionHandler::class.java)
                assertThat(context).doesNotHaveBean(FeignClientExceptionHandler::class.java)
            }
    }

    @Test
    fun `registers nothing in non-web application`() {
        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(CommonExceptionHandlingAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean(CommonGlobalExceptionHandler::class.java)
                assertThat(context).doesNotHaveBean(FeignClientExceptionHandler::class.java)
            }
    }

    @Test
    fun `backs off when service declares its own handler bean`() {
        webRunner
            .withBean(
                CommonGlobalExceptionHandler::class.java,
                java.util.function.Supplier { CommonGlobalExceptionHandler() },
            )
            .run { context ->
                assertThat(context).hasSingleBean(CommonGlobalExceptionHandler::class.java)
            }
    }
}
