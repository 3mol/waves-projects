package cc.miaooo.waves.logging

import cc.miaooo.waves.logging.config.WavesLoggingAutoConfiguration
import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.http.HttpLoggingExceptionRecorder
import cc.miaooo.waves.logging.http.HttpRequestLoggingInterceptor
import cc.miaooo.waves.logging.kafka.KafkaListenerLoggingContainerFactoryPostProcessor
import cc.miaooo.waves.logging.support.HttpPathExclusionMatcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.FilteredClassLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner
import org.springframework.boot.test.context.runner.WebApplicationContextRunner
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory
import org.springframework.web.servlet.HandlerInterceptor

class WavesLoggingAutoConfigurationTest {

    private val servletRunner = WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(WavesLoggingAutoConfiguration::class.java))

    @Test
    fun `registers http and kafka logging beans in servlet web application`() {
        servletRunner.run { context ->
            assertThat(context).hasSingleBean(WavesLoggingProperties::class.java)
            assertThat(context).hasSingleBean(HttpPathExclusionMatcher::class.java)
            assertThat(context).hasBean("wavesHttpBodyCachingFilterRegistration")
            assertThat(context).hasSingleBean(HttpLoggingExceptionRecorder::class.java)
            assertThat(context).hasSingleBean(HttpRequestLoggingInterceptor::class.java)
            assertThat(context).hasBean("wavesHttpLoggingWebMvcConfigurer")
            assertThat(context).hasSingleBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
        }
    }

    @Test
    fun `respects enable and disable flags`() {
        servletRunner
            .withPropertyValues("waves.logging.enabled=false")
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesHttpBodyCachingFilterRegistration")
                assertThat(context).doesNotHaveBean(HttpRequestLoggingInterceptor::class.java)
                assertThat(context).doesNotHaveBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
            }

        servletRunner
            .withPropertyValues("waves.logging.http.enabled=false")
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesHttpBodyCachingFilterRegistration")
                assertThat(context).doesNotHaveBean(HttpRequestLoggingInterceptor::class.java)
                assertThat(context).hasSingleBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
            }

        servletRunner
            .withPropertyValues("waves.logging.kafka.enabled=false")
            .run { context ->
                assertThat(context).hasBean("wavesHttpBodyCachingFilterRegistration")
                assertThat(context).hasSingleBean(HttpRequestLoggingInterceptor::class.java)
                assertThat(context).doesNotHaveBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
            }
    }

    @Test
    fun `skips kafka configuration when spring-kafka is absent`() {
        servletRunner
            .withClassLoader(FilteredClassLoader(AbstractKafkaListenerContainerFactory::class.java))
            .run { context ->
                assertThat(context).hasSingleBean(HttpRequestLoggingInterceptor::class.java)
                assertThat(context).doesNotHaveBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
            }
    }

    @Test
    fun `skips http configuration when servlet mvc classes are absent or in reactive or non-web apps`() {
        servletRunner
            .withClassLoader(FilteredClassLoader(HandlerInterceptor::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean(HttpRequestLoggingInterceptor::class.java)
                assertThat(context).hasSingleBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
            }

        ReactiveWebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WavesLoggingAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesHttpBodyCachingFilterRegistration")
                assertThat(context).doesNotHaveBean(HttpRequestLoggingInterceptor::class.java)
                assertThat(context).hasSingleBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
            }

        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WavesLoggingAutoConfiguration::class.java))
            .run { context ->
                assertThat(context).doesNotHaveBean("wavesHttpBodyCachingFilterRegistration")
                assertThat(context).doesNotHaveBean(HttpRequestLoggingInterceptor::class.java)
                assertThat(context).hasSingleBean(KafkaListenerLoggingContainerFactoryPostProcessor::class.java)
            }
    }
}
