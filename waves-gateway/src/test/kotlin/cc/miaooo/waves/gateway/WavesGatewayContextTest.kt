package cc.miaooo.waves.gateway

import cc.miaooo.waves.gateway.ops.EventOpsCatalogController
import cc.miaooo.waves.gateway.ops.EventOpsCatalogService
import cc.miaooo.waves.gateway.security.HttpSessionResolver
import cc.miaooo.waves.gateway.security.WavesGatewayAuthFilter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cloud.gateway.config.GatewayProperties
import org.springframework.context.ApplicationContext

@SpringBootTest
class WavesGatewayContextTest {

    @Autowired
    private lateinit var context: ApplicationContext

    @Autowired
    private lateinit var gatewayProperties: GatewayProperties

    @Test
    fun `webflux gateway context loads cleanly with auth filter and http resolver`() {
        assertThat(context.getBean(WavesGatewayAuthFilter::class.java)).isNotNull()
        assertThat(context.getBean(HttpSessionResolver::class.java)).isNotNull()
        assertThat(context.getBean(EventOpsCatalogController::class.java)).isNotNull()
        assertThat(context.getBean(EventOpsCatalogService::class.java)).isNotNull()
        assertThat(context.containsBean("wavesAuthContextFilterRegistration")).isFalse()

        val opsBaseRoute = gatewayProperties.routes.firstOrNull { it.id == "ops-base-service" }
        assertThat(opsBaseRoute).isNotNull()
        assertThat(opsBaseRoute!!.predicates.flatMap { it.args.values })
            .contains("/api/ops/waves-base/**")
    }
}
