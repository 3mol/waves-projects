package cc.miaooo.waves.gateway

import cc.miaooo.waves.gateway.security.HttpSessionResolver
import cc.miaooo.waves.gateway.security.WavesGatewayAuthFilter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext

@SpringBootTest
class WavesGatewayContextTest {

    @Autowired
    private lateinit var context: ApplicationContext

    @Test
    fun `webflux gateway context loads cleanly with auth filter and http resolver`() {
        assertThat(context.getBean(WavesGatewayAuthFilter::class.java)).isNotNull()
        assertThat(context.getBean(HttpSessionResolver::class.java)).isNotNull()
        assertThat(context.containsBean("wavesAuthContextFilterRegistration")).isFalse()
    }
}
