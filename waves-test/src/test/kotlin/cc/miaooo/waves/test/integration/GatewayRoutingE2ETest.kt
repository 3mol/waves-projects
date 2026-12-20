package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * 经网关（:8080）的路由冒烟回归（#26 / #61）：
 * 覆盖全部核心业务域与 task / transfer-plan / transfer-fulfillment 网关路由。
 *
 * 运行前提：compose 全栈环境（kafka + 10 后端 + gateway），
 * 可单独跑 smoke：`./mvnw -f waves-test/pom.xml test -Dgroups=smoke -DexcludedGroups=`。
 */
@Tag("smoke")
@Tag("integration")
class GatewayRoutingE2ETest {

    private val gateway = TestClient.forService(ServiceUrls.GATEWAY)

    @Test
    fun `goods sku list answers through gateway`() {
        // gateway route: Path=/api/sku/** -> :8081，RewritePath 保留 /api/sku 前缀
        val skus = gateway.getList<Map<String, Any>>("/api/sku")
        assertThat(skus).isNotNull
    }

    @Test
    fun `sales order list answers through gateway`() {
        // gateway route: /api/sales-order/** -> :8082，列表为分页信封
        val page = gateway.getPage<Map<String, Any>>("/api/sales-order?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `settlement order list answers through gateway`() {
        // gateway route: /api/settlement-order/** -> :8083
        val page = gateway.getPage<Map<String, Any>>("/api/settlement-order?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `supplier list answers through gateway`() {
        // gateway route: /api/supplier/** -> :8085
        val page = gateway.getPage<Map<String, Any>>("/api/supplier?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `warehouse list answers through gateway`() {
        // gateway route: /api/warehouse/** -> :8086
        val page = gateway.getPage<Map<String, Any>>("/api/warehouse?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `transfer order list answers through gateway`() {
        // gateway route: /api/transfer-order/** -> :8087
        val page = gateway.getPage<Map<String, Any>>("/api/transfer-order?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `transfer plan list answers through gateway`() {
        // gateway route: /api/transfer-plan/** -> :8087
        val page = gateway.getPage<Map<String, Any>>("/api/transfer-plan?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `transfer fulfillment list answers through gateway`() {
        // gateway route: /api/transfer-fulfillment/** -> :8087
        val page = gateway.getPage<Map<String, Any>>("/api/transfer-fulfillment?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `logistics channel list answers through gateway`() {
        // gateway route: /api/logistics-channel/** -> :8088
        val page = gateway.getPage<Map<String, Any>>("/api/logistics-channel?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `task list answers through gateway`() {
        // gateway route: /api/task/** -> :8091（TaskController.list 返回数组）
        val tasks = gateway.getList<Map<String, Any>>("/api/task")
        assertThat(tasks).isNotNull
    }

    @Test
    fun `exchange rate list answers through gateway`() {
        val page = gateway.getPage<Map<String, Any>>("/api/base/exchange-rates?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `purchase cost charge list answers through gateway`() {
        val page = gateway.getPage<Map<String, Any>>("/api/purchase-cost/charges?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `inventory cost snapshot list answers through gateway`() {
        val page = gateway.getPage<Map<String, Any>>("/api/inventory/cost/snapshots?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `credit term list answers through gateway`() {
        val page = gateway.getPage<Map<String, Any>>("/api/credit-term?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `reconciliation statement list answers through gateway`() {
        val page = gateway.getPage<Map<String, Any>>("/api/reconciliation-statement?page=0&size=5")
        assertThat(page.content).isNotNull
    }

    @Test
    fun `stats overview answers through gateway`() {
        val overview = gateway.get<Map<String, Any>>("/api/stats/overview")
        assertThat(overview).isNotNull
        assertThat(overview["grossProfitBase"]).isNotNull
    }
}
