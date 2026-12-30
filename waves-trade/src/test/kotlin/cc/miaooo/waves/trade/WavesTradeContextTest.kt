package cc.miaooo.waves.trade

import cc.miaooo.waves.common.security.PermissionReporter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
    properties = [
        "spring.kafka.listener.auto-startup=false",
        "waves.auth.enforce=false",
        "waves.auth.permission-report.enabled=false",
    ],
)
class WavesTradeContextTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var permissionReporter: PermissionReporter

    @Autowired
    private lateinit var environment: Environment

    @Test
    fun `only trade application properties is present on classpath`() {
        val resources = javaClass.classLoader.getResources("application.properties").toList()
        assertThat(resources).hasSize(1)
        assertThat(environment.getProperty("goods.service.url")).startsWith("http://127.0.0.1:")
    }

    @Test
    fun `collects permissions from both goods and order domains without conflict`() {
        val permissions = permissionReporter.collectPermissions()
        val domains = permissions.map { it.domain }.toSet()
        assertThat(domains).containsExactlyInAnyOrder("goods", "order")
        assertThat(permissions.size).isGreaterThan(0)
        assertThat(permissions.map { it.code }.distinct()).hasSize(permissions.size)
    }

    @Test
    fun `serves endpoints from both goods and order domains`() {
        val paths = listOf(
            "/api/category",
            "/api/sku",
            "/api/goods",
            "/api/sales-order",
        )
        for (path in paths) {
            mockMvc.perform(get(path))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.code").value(200))
        }
    }
}
