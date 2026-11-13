package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * 经网关（:8080）的路由冒烟回归（#26）：此前 53 个 E2E 用例全部直连后端端口，
 * 网关 31 条路由（Path 路由 + RewritePath 前缀保留）零自动化验证——改坏
 * application.properties 任一条路由，所有测试依旧绿。
 *
 * 对 7 个业务域各挑 1 个只读列表端点经 `http://localhost:8080/api/{service}/...`
 * 前缀调用：TestClient 已断言业务 code=200，HTTP 非 2xx 时 RestTemplate 直接抛异常。
 * 改坏任一网关路由（删 predicate / 改 RewritePath）对应用例即红。
 *
 * 运行前提：compose 全栈环境（kafka + 10 后端 + gateway），与其它 integration
 * 用例相同：`./mvnw -f waves-test/pom.xml test -Dgroups=integration -DexcludedGroups=`。
 */
@Tag("integration")
class GatewayRoutingE2ETest {

    private val gateway = TestClient(ServiceUrls.GATEWAY)

    @Test
    fun `goods sku list answers through gateway`() {
        // gateway route[8]: Path=/api/sku/** -> :8081，RewritePath 保留 /api/sku 前缀
        val skus = gateway.get<List<Map<String, Any>>>("/api/sku")
        assertThat(skus).isNotNull
    }

    @Test
    fun `sales order list answers through gateway`() {
        // gateway route[1]: /api/sales-order/** -> :8082，列表为分页信封
        val page = gateway.get<Map<String, Any>>("/api/sales-order?page=0&size=5")
        assertThat(page["content"]).isNotNull
    }

    @Test
    fun `settlement order list answers through gateway`() {
        // gateway route[27]: /api/settlement-order/** -> :8083
        val page = gateway.get<Map<String, Any>>("/api/settlement-order?page=0&size=5")
        assertThat(page["content"]).isNotNull
    }

    @Test
    fun `supplier list answers through gateway`() {
        // gateway route[9]: /api/supplier/** -> :8085
        val page = gateway.get<Map<String, Any>>("/api/supplier?page=0&size=5")
        assertThat(page["content"]).isNotNull
    }

    @Test
    fun `warehouse list answers through gateway`() {
        // gateway route[14]: /api/warehouse/** -> :8086
        val page = gateway.get<Map<String, Any>>("/api/warehouse?page=0&size=5")
        assertThat(page["content"]).isNotNull
    }

    @Test
    fun `transfer order list answers through gateway`() {
        // gateway route[25]: /api/transfer-order/** -> :8087
        val page = gateway.get<Map<String, Any>>("/api/transfer-order?page=0&size=5")
        assertThat(page["content"]).isNotNull
    }

    @Test
    fun `logistics channel list answers through gateway`() {
        // gateway route[20]: /api/logistics-channel/** -> :8088
        val page = gateway.get<Map<String, Any>>("/api/logistics-channel?page=0&size=5")
        assertThat(page["content"]).isNotNull
    }
}
