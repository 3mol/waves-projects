package cc.miaooo.waves.common.security

import jakarta.servlet.Filter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.FilteredClassLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner
import org.springframework.boot.test.context.runner.WebApplicationContextRunner

class WavesServletSecurityAutoConfigurationTest {

    private val servletRunner = WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(WavesServletSecurityAutoConfiguration::class.java))

    @Test
    fun `registers filter, interceptor, reporter, feign interceptor and security exception advice in servlet web app`() {
        servletRunner.run { context ->
            assertThat(context).hasBean("wavesAuthContextFilterRegistration")
            assertThat(context).hasSingleBean(WavesSecurityExceptionHandler::class.java)
            assertThat(context).hasSingleBean(WavesAuthProperties::class.java)
            assertThat(context).hasSingleBean(PermissionInterceptor::class.java)
            assertThat(context).hasSingleBean(PermissionReporter::class.java)
            assertThat(context).hasSingleBean(WavesFeignAuthInterceptor::class.java)
        }
    }

    @Test
    fun `skips feign interceptor when feign-core is absent`() {
        servletRunner
            .withClassLoader(FilteredClassLoader(feign.RequestInterceptor::class.java))
            .run { context ->
                assertThat(context).hasSingleBean(PermissionInterceptor::class.java)
                assertThat(context).doesNotHaveBean("wavesFeignAuthInterceptor")
            }
    }

    @Test
    fun `skips servlet filter registration when servlet Filter class is absent`() {
        servletRunner
            .withClassLoader(FilteredClassLoader(Filter::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesAuthContextFilterRegistration")
            }
    }

    @Test
    fun `registers nothing in reactive webflux or non-web applications`() {
        ReactiveWebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WavesServletSecurityAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesAuthContextFilterRegistration")
                assertThat(context).doesNotHaveBean(WavesSecurityExceptionHandler::class.java)
            }

        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WavesServletSecurityAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesAuthContextFilterRegistration")
                assertThat(context).doesNotHaveBean(WavesSecurityExceptionHandler::class.java)
            }
    }
}
