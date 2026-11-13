package cc.miaooo.waves.test.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * ServiceUrls 构造逻辑单测（#26）：网关地址首次进入 E2E 的 URL 体系，
 * 这里锁定默认值与「无尾斜杠 + 显式端口」的拼接前提——TestClient 用
 * `"$baseUrl$path"` 字符串拼接，带尾斜杠的 baseUrl 会产生 `//api/...` 双斜杠路径。
 */
class ServiceUrlsTest {

    @Test
    fun `gateway default url is localhost 8080`() {
        assertThat(ServiceUrls.GATEWAY).isEqualTo("http://localhost:8080")
    }

    @Test
    fun `all service base urls are well-formed http addresses without trailing slash`() {
        val urls = mapOf(
            "gateway" to ServiceUrls.GATEWAY,
            "goods" to ServiceUrls.GOODS,
            "inventory" to ServiceUrls.INVENTORY,
            "purchase" to ServiceUrls.PURCHASE,
            "order" to ServiceUrls.ORDER,
            "logistics" to ServiceUrls.LOGISTICS,
            "settlement" to ServiceUrls.SETTLEMENT,
            "transfer" to ServiceUrls.TRANSFER,
        )
        urls.forEach { (name, url) ->
            assertThat(url.startsWith("http://")).overridingErrorMessage("$name url scheme").isTrue()
            assertThat(url.endsWith("/")).overridingErrorMessage("$name url must not end with '/'").isFalse()
            val port = url.substringAfterLast(':').toIntOrNull()
            assertThat(port).overridingErrorMessage("$name port").isNotNull().isBetween(1, 65535)
        }
        // 显式端口彼此独立（goods 8081 / order 8082 / settlement 8083 / ... / gateway 8080）
        assertThat(urls.values.toSet()).hasSize(urls.size)
    }

    @Test
    fun `gateway path joining yields the documented route prefixes`() {
        // 与 GatewayRoutingE2ETest 的 7 条路由前缀保持一致：
        // 网关前缀 = 后端 controller @RequestMapping 值（RewritePath 前缀保留语义）
        val routes = listOf(
            "/api/sku", "/api/sales-order", "/api/settlement-order",
            "/api/supplier", "/api/warehouse", "/api/transfer-order", "/api/logistics-channel",
        )
        routes.forEach { path ->
            assertThat(path).startsWith("/api/").doesNotContain("//")
            assertThat("${ServiceUrls.GATEWAY}$path")
                .isEqualTo("http://localhost:8080$path")
        }
        assertThat(routes.toSet()).hasSize(routes.size)
    }
}
