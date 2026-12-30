package cc.miaooo.waves.supplychain

import cc.miaooo.waves.common.security.PermissionReporter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
    properties = [
        "spring.kafka.listener.auto-startup=false",
        "waves.auth.enforce=false",
        "waves.auth.permission-report.enabled=false",
        "waves.inventory.channel.worker-enabled=false",
        "waves.inventory.channel.reconcile.enabled=false",
    ],
)
class WavesSupplyChainContextTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var permissionReporter: PermissionReporter

    @TestConfiguration
    class NoDatabaseConfig {
        @Bean
        fun testTransactionManager(): PlatformTransactionManager =
            object : AbstractPlatformTransactionManager() {
                override fun doGetTransaction(): Any = Any()
                override fun doBegin(transaction: Any, definition: TransactionDefinition) {}
                override fun doCommit(status: DefaultTransactionStatus) {}
                override fun doRollback(status: DefaultTransactionStatus) {}
            }
    }

    @Test
    fun `only supply-chain application properties is present on classpath`() {
        val resources = javaClass.classLoader.getResources("application.properties").toList()
        assertThat(resources).hasSize(1)
    }

    @Test
    fun `collects permissions from all five supply-chain domains without conflict`() {
        val permissions = permissionReporter.collectPermissions()
        val domains = permissions.map { it.domain }.toSet()
        assertThat(domains).containsExactlyInAnyOrder(
            "inventory",
            "purchase",
            "transfer",
            "logistics",
            "settlement",
        )
        assertThat(permissions.size).isGreaterThan(0)
        assertThat(permissions.map { it.code }.distinct()).hasSize(permissions.size)
    }

    @Test
    fun `serves endpoints from all five supply-chain domains`() {
        val paths = listOf(
            "/api/warehouse",
            "/api/supplier",
            "/api/transfer-plan",
            "/api/logistics-channel",
            "/api/settlement-order",
        )
        for (path in paths) {
            mockMvc.perform(get(path))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.code").value(200))
        }
    }
}
