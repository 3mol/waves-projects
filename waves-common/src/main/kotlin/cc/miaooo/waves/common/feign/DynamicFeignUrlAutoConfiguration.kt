package cc.miaooo.waves.common.feign

import feign.RequestInterceptor
import feign.RequestTemplate
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.core.env.Environment

/**
 * 运行期 OpenFeign 目标地址覆盖自动配置。
 *
 * 背景：Spring Cloud OpenFeign 在 AOT / GraalVM Native 构建期会解析并固化
 * `@FeignClient(url = "${xxx.service.url:...}")`。通过本拦截器在运行期读取
 * 环境变量/配置项覆盖目标 URL：
 * - 生产/试用容器默认走 Docker 服务域名 + `8080` 端口（如 `http://waves-goods:8080`）；
 * - 本地或 Mock 测试时仅需注入对应环境变量（如 `GOODS_SERVICE_URL=http://mock:18080`）即可即时生效，无需重编镜像。
 */
@AutoConfiguration
@ConditionalOnClass(name = ["feign.RequestInterceptor"])
class DynamicFeignUrlAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = ["dynamicFeignUrlInterceptor"])
    fun dynamicFeignUrlInterceptor(environment: Environment): RequestInterceptor =
        DynamicFeignUrlInterceptor(environment)
}

class DynamicFeignUrlInterceptor(
    private val environment: Environment,
) : RequestInterceptor {

    override fun apply(template: RequestTemplate) {
        val target = template.feignTarget() ?: return
        val propertyKey = SERVICE_PROPERTY_KEYS[target.name()] ?: return
        val overrideUrl = environment.getProperty(propertyKey)?.trim()?.trimEnd('/') ?: return
        if (overrideUrl.isEmpty()) return
        val currentUrl = target.url().trimEnd('/')
        if (overrideUrl.equals(currentUrl, ignoreCase = true)) return
        template.target(overrideUrl)
    }

    companion object {
        val SERVICE_PROPERTY_KEYS: Map<String, String> = mapOf(
            "waves-goods" to "goods.service.url",
            "waves-base" to "base.service.url",
            "waves-inventory" to "inventory.service.url",
            "waves-logistics" to "logistics.service.url",
            "waves-settlement" to "settlement.service.url",
            "waves-order" to "order.service.url",
        )
    }
}
