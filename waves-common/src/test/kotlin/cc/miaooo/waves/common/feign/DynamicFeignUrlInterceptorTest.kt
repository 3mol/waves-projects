package cc.miaooo.waves.common.feign

import feign.RequestTemplate
import feign.Target
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.mock.env.MockEnvironment

class DynamicFeignUrlInterceptorTest {

    @Test
    fun `overrides baked-in feign target URL at runtime when property is set`() {
        val env = MockEnvironment().withProperty("goods.service.url", "http://mock-goods:18080/")
        val interceptor = DynamicFeignUrlInterceptor(env)
        val target = Target.HardCodedTarget(Any::class.java, "waves-goods", "http://waves-goods:8080")
        val template = RequestTemplate()
            .feignTarget(target)
            .method(feign.Request.HttpMethod.GET)
            .uri("/api/goods")
            .resolve(emptyMap<String, Any>())

        interceptor.apply(template)
        val request = target.apply(template)

        assertThat(request.url()).isEqualTo("http://mock-goods:18080/api/goods")
    }

    @Test
    fun `keeps default docker service URL when override property is absent or unchanged`() {
        val env = MockEnvironment()
        val interceptor = DynamicFeignUrlInterceptor(env)
        val target = Target.HardCodedTarget(Any::class.java, "waves-goods", "http://waves-goods:8080")
        val template = RequestTemplate()
            .feignTarget(target)
            .method(feign.Request.HttpMethod.GET)
            .uri("/api/goods")
            .resolve(emptyMap<String, Any>())

        interceptor.apply(template)
        val request = target.apply(template)

        assertThat(request.url()).isEqualTo("http://waves-goods:8080/api/goods")

        val sameEnv = MockEnvironment().withProperty("goods.service.url", "http://waves-goods:8080")
        val sameTemplate = RequestTemplate()
            .feignTarget(target)
            .method(feign.Request.HttpMethod.GET)
            .uri("/api/goods")
            .resolve(emptyMap<String, Any>())
        DynamicFeignUrlInterceptor(sameEnv).apply(sameTemplate)
        assertThat(target.apply(sameTemplate).url()).isEqualTo("http://waves-goods:8080/api/goods")
    }

    @Test
    fun `ignores unknown feign service names and auto-configuration creates bean`() {
        val env = MockEnvironment().withProperty("goods.service.url", "http://mock-goods:18080")
        val interceptor = DynamicFeignUrlAutoConfiguration().dynamicFeignUrlInterceptor(env)
        val target = Target.HardCodedTarget(Any::class.java, "external-api", "http://example.com:9000")
        val template = RequestTemplate()
            .feignTarget(target)
            .method(feign.Request.HttpMethod.GET)
            .uri("/ping")
            .resolve(emptyMap<String, Any>())

        interceptor.apply(template)
        assertThat(target.apply(template).url()).isEqualTo("http://example.com:9000/ping")
    }
}
