package cc.miaooo.waves.demo

import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.RoleConfig
import cc.miaooo.waves.demo.roles.BuyerRole
import cc.miaooo.waves.demo.roles.FinanceRole
import cc.miaooo.waves.demo.roles.ReceiverRole
import cc.miaooo.waves.demo.roles.SupplierRole
import cc.miaooo.waves.demo.roles.TaskUserRole
import cc.miaooo.waves.demo.roles.TransferOpsRole
import cc.miaooo.waves.demo.roles.TransferPlannerRole
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers
import org.mockito.Mockito
import org.mockito.Mockito.`when`

class P2RolesTests {

    private val mapper = jacksonObjectMapper()
    private val props = DemoProperties()

    private fun json(raw: String): JsonNode = mapper.readTree(raw)

    private fun roleCfg(name: String, extra: Map<String, Any> = emptyMap()) =
        RoleConfig(role = name, displayName = name, actor = "demo_$name", extra = extra)

    private fun mockHttp(): RoleHttpClient = Mockito.mock(RoleHttpClient::class.java)

    private fun eqStr(value: String): String = ArgumentMatchers.eq(value) ?: value

    private fun anyStr(): String = ArgumentMatchers.anyString() ?: ""

    private fun anyObj(): Any? = ArgumentMatchers.nullable(Any::class.java)

    @Test
    fun `buyer creates and submits PO when warehouse stock below threshold`() {
        val http = mockHttp()
        `when`(http.getJson(eqStr("buyer"), eqStr("demo_buyer"), eqStr("r1"), eqStr("/api/purchase-order?page=0&size=10&status=DRAFT")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("buyer"), eqStr("demo_buyer"), eqStr("r1"), eqStr("/api/inventory/by-warehouse/DEMO-WH-MAIN")))
            .thenReturn(json("""[{"skuCode":"DEMO-SKU-01","availableQty":50},{"skuCode":"DEMO-SKU-02","availableQty":500},{"skuCode":"DEMO-SKU-03","availableQty":500}]"""))
        `when`(http.getJson(eqStr("buyer"), eqStr("demo_buyer"), eqStr("r1"), eqStr("/api/purchase-order?page=0&size=50&status=SUBMITTED&status=CONFIRMED&status=SHIPPED&status=PARTIAL_RECEIVED")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.postJson(eqStr("buyer"), eqStr("demo_buyer"), eqStr("r1"), eqStr("/api/purchase-order"), anyObj()))
            .thenReturn(json("""{"status":"DRAFT"}"""))
        `when`(http.putJson(eqStr("buyer"), eqStr("demo_buyer"), eqStr("r1"), anyStr(), anyObj()))
            .thenReturn(json("""{"status":"SUBMITTED"}"""))

        val buyer = BuyerRole(props)
        val cfg = roleCfg("buyer", mapOf("reorderThreshold" to 200, "reorderQty" to 300))
        val poll = buyer.poll(cfg, "r1", http)

        assertThat(poll.tasks).hasSize(1)
        assertThat(poll.tasks[0].docCode).isEqualTo("DEMO-SKU-01")
        assertThat(buyer.execute(poll.tasks[0], cfg, "r1", http)).isEqualTo("SUBMITTED")
    }

    @Test
    fun `supplier confirms submitted PO and ships confirmed PO`() {
        val http = mockHttp()
        `when`(http.getJson(eqStr("supplier"), eqStr("demo_supplier"), eqStr("r1"), eqStr("/api/purchase-order?page=0&size=10&status=SUBMITTED")))
            .thenReturn(json("""{"content":[{"purchaseOrderCode":"PO-1"}],"total":1}"""))
        `when`(http.getJson(eqStr("supplier"), eqStr("demo_supplier"), eqStr("r1"), eqStr("/api/purchase-order?page=0&size=10&status=CONFIRMED")))
            .thenReturn(json("""{"content":[{"purchaseOrderCode":"PO-2"}],"total":1}"""))
        `when`(http.putJson(eqStr("supplier"), eqStr("demo_supplier"), eqStr("r1"), eqStr("/api/purchase-order/code/PO-2/ship"), anyObj()))
            .thenReturn(json("""{"status":"SHIPPED"}"""))
        `when`(http.putJson(eqStr("supplier"), eqStr("demo_supplier"), eqStr("r1"), eqStr("/api/purchase-order/code/PO-1/confirm"), anyObj()))
            .thenReturn(json("""{"status":"CONFIRMED"}"""))

        val supplier = SupplierRole()
        val cfg = roleCfg("supplier")
        val poll = supplier.poll(cfg, "r1", http)

        assertThat(poll.backlog).isEqualTo(2L)
        assertThat(supplier.execute(poll.tasks[0], cfg, "r1", http)).isEqualTo("SHIPPED")
        assertThat(supplier.execute(poll.tasks[1], cfg, "r1", http)).isEqualTo("CONFIRMED")
    }

    @Test
    fun `receiver creates and confirms receive order for shipped PO`() {
        val http = mockHttp()
        `when`(http.getJson(eqStr("receiver"), eqStr("demo_receiver"), eqStr("r1"), eqStr("/api/receive-order?page=0&size=10&status=DRAFT")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("receiver"), eqStr("demo_receiver"), eqStr("r1"), eqStr("/api/purchase-order?page=0&size=10&status=SHIPPED&status=PARTIAL_RECEIVED")))
            .thenReturn(json("""{"content":[{"purchaseOrderCode":"PO-9","supplierCode":"DEMO-SUP","status":"SHIPPED","items":[{"skuCode":"DEMO-SKU-01","quantity":100,"receivedQuantity":40}]}],"total":1}"""))
        `when`(http.getJson(eqStr("receiver"), eqStr("demo_receiver"), eqStr("r1"), eqStr("/api/inbound-order?page=0&size=10&status=PROCESSING")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.postJson(eqStr("receiver"), eqStr("demo_receiver"), eqStr("r1"), eqStr("/api/receive-order"), anyObj()))
            .thenReturn(json("""{"status":"DRAFT"}"""))
        `when`(http.putJson(eqStr("receiver"), eqStr("demo_receiver"), eqStr("r1"), anyStr(), anyObj()))
            .thenReturn(json("""{"status":"CONFIRMED"}"""))

        val receiver = ReceiverRole(props)
        val cfg = roleCfg("receiver")
        val poll = receiver.poll(cfg, "r1", http)

        assertThat(poll.tasks).hasSize(1)
        assertThat(receiver.execute(poll.tasks[0], cfg, "r1", http)).isEqualTo("CONFIRMED")
    }

    @Test
    fun `transfer planner creates plan and order when sub warehouse stock is low`() {
        val http = mockHttp()
        `when`(http.getJson(eqStr("transfer_planner"), eqStr("demo_transfer_planner"), eqStr("r1"), eqStr("/api/transfer-order?page=0&size=10&status=DRAFT")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("transfer_planner"), eqStr("demo_transfer_planner"), eqStr("r1"), eqStr("/api/inventory/by-warehouse/DEMO-WH-MAIN")))
            .thenReturn(json("""[{"skuCode":"DEMO-SKU-01","availableQty":400}]"""))
        `when`(http.getJson(eqStr("transfer_planner"), eqStr("demo_transfer_planner"), eqStr("r1"), eqStr("/api/inventory/by-warehouse/DEMO-WH-SUB")))
            .thenReturn(json("""[{"skuCode":"DEMO-SKU-01","availableQty":10}]"""))
        `when`(http.getJson(eqStr("transfer_planner"), eqStr("demo_transfer_planner"), eqStr("r1"), ArgumentMatchers.startsWith("/api/transfer-order?page=0&size=50") ?: ""))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.postJson(eqStr("transfer_planner"), eqStr("demo_transfer_planner"), eqStr("r1"), anyStr(), anyObj()))
            .thenReturn(json("""{"status":"DRAFT"}"""))
        `when`(http.putJson(eqStr("transfer_planner"), eqStr("demo_transfer_planner"), eqStr("r1"), anyStr(), anyObj()))
            .thenReturn(json("""{"status":"CONFIRMED"}"""))

        val planner = TransferPlannerRole(props)
        val cfg = roleCfg("transfer_planner", mapOf("transferThreshold" to 50, "transferQty" to 50))
        val poll = planner.poll(cfg, "r1", http)

        assertThat(poll.tasks).hasSize(1)
        assertThat(poll.tasks[0].docCode).isEqualTo("DEMO-SKU-01")
        assertThat(planner.execute(poll.tasks[0], cfg, "r1", http)).isEqualTo("CONFIRMED")
    }

    @Test
    fun `transfer ops advances MPS delivery and finance creates settlement order`() {
        val http = mockHttp()
        `when`(http.getJson(eqStr("transfer_ops"), eqStr("demo_transfer_ops"), eqStr("r1"), eqStr("/api/transfer-order?page=0&size=10&status=CONFIRMED")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("transfer_ops"), eqStr("demo_transfer_ops"), eqStr("r1"), eqStr("/api/transfer-fulfillment?page=0&size=10&status=PENDING")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("transfer_ops"), eqStr("demo_transfer_ops"), eqStr("r1"), eqStr("/api/transfer-fulfillment?page=0&size=10&status=WAREHOUSE_PROCESSING")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("transfer_ops"), eqStr("demo_transfer_ops"), eqStr("r1"), eqStr("/api/transfer-fulfillment?page=0&size=10&status=WAIT_TRANSPORT")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("transfer_ops"), eqStr("demo_transfer_ops"), eqStr("r1"), eqStr("/api/multi-package-shipment?page=0&size=10&status=CREATED")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("transfer_ops"), eqStr("demo_transfer_ops"), eqStr("r1"), eqStr("/api/multi-package-shipment?page=0&size=10&status=IN_TRANSIT")))
            .thenReturn(json("""{"content":[{"shipmentCode":"MPS-1","boxes":[{"boxCode":"BOX-1","status":"DISPATCHED"}]}],"total":1}"""))
        `when`(http.putJson(eqStr("transfer_ops"), eqStr("demo_transfer_ops"), eqStr("r1"), eqStr("/api/multi-package-shipment/code/MPS-1/deliver-box"), anyObj()))
            .thenReturn(json("""{"status":"COMPLETED"}"""))

        val ops = TransferOpsRole(props)
        val opsCfg = roleCfg("transfer_ops")
        val opsPoll = ops.poll(opsCfg, "r1", http)
        assertThat(ops.execute(opsPoll.tasks.single(), opsCfg, "r1", http)).isEqualTo("COMPLETED")

        `when`(http.getJson(eqStr("finance"), eqStr("demo_finance"), eqStr("r1"), eqStr("/api/settlement-order?page=0&size=10&status=DRAFT")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("finance"), eqStr("demo_finance"), eqStr("r1"), eqStr("/api/settlement-order?page=0&size=10&status=CONFIRMED")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("finance"), eqStr("demo_finance"), eqStr("r1"), eqStr("/api/settlement-order?page=0&size=10&status=RECONCILED&status=PARTIALLY_PAID")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("finance"), eqStr("demo_finance"), eqStr("r1"), eqStr("/api/settlement-order?page=0&size=10&status=PAID")))
            .thenReturn(json("""{"content":[],"total":0}"""))
        `when`(http.getJson(eqStr("finance"), eqStr("demo_finance"), eqStr("r1"), eqStr("/api/settlement-item?unbilled=true&page=0&size=20")))
            .thenReturn(json("""{"content":[{"itemCode":"SI-1","direction":"PAYABLE","counterpartyType":"SUPPLIER","counterpartyCode":"DEMO-SUP"}],"total":1}"""))
        `when`(http.postJson(eqStr("finance"), eqStr("demo_finance"), eqStr("r1"), eqStr("/api/settlement-order"), anyObj()))
            .thenReturn(json("""{"status":"DRAFT"}"""))

        val finance = FinanceRole()
        val finCfg = roleCfg("finance")
        val finPoll = finance.poll(finCfg, "r1", http)
        assertThat(finPoll.tasks).hasSize(1)
        assertThat(finance.execute(finPoll.tasks[0], finCfg, "r1", http)).isEqualTo("DRAFT")
    }

    @Test
    fun `task user exports sku when idle`() {
        val http = mockHttp()
        `when`(http.getJson(eqStr("task_user"), eqStr("demo_task_user"), eqStr("r1"), eqStr("/api/task")))
            .thenReturn(json("""[{"taskCode":"T-1","status":"SUCCESS"}]"""))
        `when`(http.postJson(eqStr("task_user"), eqStr("demo_task_user"), eqStr("r1"), eqStr("/api/task/export"), anyObj()))
            .thenReturn(json("""{"status":"PENDING"}"""))

        val taskUser = TaskUserRole()
        val cfg = roleCfg("task_user")
        val poll = taskUser.poll(cfg, "r1", http)

        assertThat(poll.tasks).hasSize(1)
        assertThat(taskUser.execute(poll.tasks[0], cfg, "r1", http)).isEqualTo("PENDING")
    }
}
