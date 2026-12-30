package cc.miaooo.waves.test.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * ServiceUrls 构造逻辑单测（#26 / #61）：
 * - 锁定默认值与「无尾斜杠 + 显式端口」的拼接前提（TestClient 直接使用 `"$baseUrl$path"`）
 * - 验证 `-Duse.gateway=true` 一键把所有域客户端切换为经网关调用
 */
class ServiceUrlsTest {

    @Test
    fun `gateway default url is localhost 8080`() {
        withSystemProperties(mapOf("use.gateway" to null, "gateway.url" to null)) {
            assertThat(ServiceUrls.GATEWAY).isEqualTo("http://localhost:8080")
        }
    }

    @Test
    fun `all service base urls are well-formed http addresses without trailing slash`() {
        withSystemProperties(
            mapOf(
                "use.gateway" to null,
                "gateway.url" to null,
                "goods.url" to null,
                "inventory.url" to null,
                "purchase.url" to null,
                "order.url" to null,
                "logistics.url" to null,
                "settlement.url" to null,
                "transfer.url" to null,
                "task.url" to null,
                "auth.url" to null,
                "base.url" to null,
                "order-sync.url" to null,
                "stats.url" to null,
            )
        ) {
            val urls = mapOf(
                "gateway" to ServiceUrls.GATEWAY,
                "trade" to ServiceUrls.TRADE,
                "supply-chain" to ServiceUrls.SUPPLY_CHAIN,
                "connector" to ServiceUrls.CONNECTOR,
                "task" to ServiceUrls.TASK,
                "auth" to ServiceUrls.AUTH,
                "base" to ServiceUrls.BASE,
                "stats" to ServiceUrls.STATS,
            )
            urls.forEach { (name, url) ->
                assertThat(url.startsWith("http://")).overridingErrorMessage("$name url scheme").isTrue()
                assertThat(url.endsWith("/")).overridingErrorMessage("$name url must not end with '/'").isFalse()
                val port = url.substringAfterLast(':').toIntOrNull()
                assertThat(port).overridingErrorMessage("$name port").isNotNull().isBetween(1, 65535)
            }
            assertThat(urls.values.toSet()).hasSize(urls.size)
            assertThat(ServiceUrls.GOODS).isEqualTo(ServiceUrls.TRADE)
            assertThat(ServiceUrls.ORDER).isEqualTo(ServiceUrls.TRADE)
            assertThat(ServiceUrls.INVENTORY).isEqualTo(ServiceUrls.SUPPLY_CHAIN)
            assertThat(ServiceUrls.PURCHASE).isEqualTo(ServiceUrls.SUPPLY_CHAIN)
            assertThat(ServiceUrls.LOGISTICS).isEqualTo(ServiceUrls.SUPPLY_CHAIN)
            assertThat(ServiceUrls.SETTLEMENT).isEqualTo(ServiceUrls.SUPPLY_CHAIN)
            assertThat(ServiceUrls.TRANSFER).isEqualTo(ServiceUrls.SUPPLY_CHAIN)
            assertThat(ServiceUrls.ORDER_SYNC).isEqualTo(ServiceUrls.CONNECTOR)
        }
    }

    @Test
    fun `gateway path joining yields the documented route prefixes`() {
        withSystemProperties(mapOf("use.gateway" to null, "gateway.url" to null)) {
            val routes = listOf(
                "/api/sku", "/api/sales-order", "/api/settlement-order",
                "/api/supplier", "/api/warehouse", "/api/transfer-order",
                "/api/logistics-channel", "/api/task",
                "/api/transfer-plan", "/api/transfer-fulfillment",
                "/api/stats",
            )
            routes.forEach { path ->
                assertThat(path).startsWith("/api/").doesNotContain("//")
                assertThat("${ServiceUrls.GATEWAY}$path")
                    .isEqualTo("http://localhost:8080$path")
            }
            assertThat(routes.toSet()).hasSize(routes.size)
        }
    }

    @Test
    fun `use gateway system property routes all domain urls through gateway without trailing slash`() {
        withSystemProperties(
            mapOf(
                "use.gateway" to "true",
                "gateway.url" to "http://localhost:18080/",
            )
        ) {
            assertThat(ServiceUrls.USE_GATEWAY).isTrue()
            assertThat(ServiceUrls.GATEWAY).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.TRADE).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.SUPPLY_CHAIN).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.CONNECTOR).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.GOODS).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.INVENTORY).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.PURCHASE).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.ORDER).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.LOGISTICS).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.SETTLEMENT).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.TRANSFER).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.TASK).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.AUTH).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.BASE).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.ORDER_SYNC).isEqualTo("http://localhost:18080")
            assertThat(ServiceUrls.STATS).isEqualTo("http://localhost:18080")
        }
    }

    private fun withSystemProperties(overrides: Map<String, String?>, block: () -> Unit) {
        val previous = overrides.keys.associateWith { System.getProperty(it) }
        try {
            overrides.forEach { (k, v) ->
                if (v == null) System.clearProperty(k) else System.setProperty(k, v)
            }
            block()
        } finally {
            previous.forEach { (k, old) ->
                if (old == null) System.clearProperty(k) else System.setProperty(k, old)
            }
        }
    }
}
