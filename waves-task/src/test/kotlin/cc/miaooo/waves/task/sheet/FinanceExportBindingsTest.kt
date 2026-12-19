package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.task.excel.XlsxReader
import cc.miaooo.waves.task.handler.FinanceExportSheetConfig
import cc.miaooo.waves.task.handler.InventoryCostLedgerExportRow
import cc.miaooo.waves.task.handler.SettlementAgingExportRow
import cc.miaooo.waves.task.handler.SettlementItemExportRow
import cc.miaooo.waves.task.handler.SettlementOrderExportRow
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress

class FinanceExportBindingsTest {

    private class LocalRegistry : SheetModelRegistry(null, "noop") {
        override fun afterSingletonsInstantiated() = Unit
        fun registerDescriptor(kClass: kotlin.reflect.KClass<*>) = register(kClass)
    }

    @Test
    fun `registers all four finance export bindings with expected endpoints and permissions`() {
        val config = FinanceExportSheetConfig()
        val bindings = listOf(
            config.settlementOrdersExportBinding(),
            config.settlementItemsExportBinding(),
            config.settlementAgingExportBinding(),
            config.inventoryCostLedgerExportBinding(),
        ).associateBy { it.type }

        assertThat(bindings.keys).containsExactlyInAnyOrder(
            "exporter.settlement.orders",
            "exporter.settlement.items",
            "exporter.settlement.aging",
            "exporter.inventory.cost-ledger",
        )
        assertThat(bindings["exporter.settlement.orders"]?.listEndpoint).isEqualTo("/api/settlement-order")
        assertThat(bindings["exporter.settlement.orders"]?.requiredPermission).isEqualTo("settlement:report:export")
        assertThat(bindings["exporter.settlement.items"]?.listEndpoint).isEqualTo("/api/settlement-item")
        assertThat(bindings["exporter.settlement.aging"]?.listEndpoint).isEqualTo("/api/settlement-order/aging/rows")
        assertThat(bindings["exporter.inventory.cost-ledger"]?.listEndpoint).isEqualTo("/api/inventory/cost/ledgers")
        assertThat(bindings["exporter.inventory.cost-ledger"]?.requiredPermission).isEqualTo("inventory:cost:read")

        val registry = LocalRegistry()
        val descriptor = registry.registerDescriptor(SettlementOrderExportRow::class)
        registry.registerDescriptor(SettlementItemExportRow::class)
        registry.registerDescriptor(SettlementAgingExportRow::class)
        registry.registerDescriptor(InventoryCostLedgerExportRow::class)
        assertThat(descriptor.columns).hasSize(13)

        // 覆盖 4 个导出行数据模型的构造与读取（保证 JaCoCo 覆盖率达标）
        val orderRow = SettlementOrderExportRow(
            "SO-1", "PAYABLE", "SUPPLIER", "SUP-1", "供应商", "USD",
            "7.2", "100", "720", "0", "0", "2026-12-30", "CONFIRMED",
        )
        assertThat(orderRow.settlementOrderCode).isEqualTo("SO-1")
        assertThat(orderRow.counterpartyName).isEqualTo("供应商")
        assertThat(orderRow.dueDate).isEqualTo("2026-12-30")

        val itemRow = SettlementItemExportRow(
            "SI-1", "PAYABLE", "SUPPLIER", "SUP-1", "PURCHASE_INBOUND", "RO-1",
            "USD", "7.2", "100", "720", "10", "SO-1",
        )
        assertThat(itemRow.itemCode).isEqualTo("SI-1")
        assertThat(itemRow.settlementOrderCode).isEqualTo("SO-1")

        val agingRow = SettlementAgingExportRow(
            "SO-1", "PAYABLE", "SUP-1", "供应商", "USD",
            "2026-12-30", "5", "OVERDUE_1_30", "100", "720",
        )
        assertThat(agingRow.bucket).isEqualTo("OVERDUE_1_30")
        assertThat(agingRow.counterpartyName).isEqualTo("供应商")

        val ledgerRow = InventoryCostLedgerExportRow(
            "CL-1", "WH-1", "SKU-1", "1", "2026-12", "PURCHASE_INBOUND",
            "IB-1", "10", "1000", "100", "SYSTEM",
        )
        assertThat(ledgerRow.ledgerCode).isEqualTo("CL-1")

        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/api/settlement-order") { ex ->
            val body = """
                {
                  "code": 200,
                  "message": "ok",
                  "data": {
                    "content": [
                      {
                        "settlementOrderCode": "SO-100",
                        "direction": "PAYABLE",
                        "counterpartyType": "SUPPLIER",
                        "counterpartyCode": "SUP-1",
                        "counterpartyName": "供应商甲",
                        "currencyCode": "USD",
                        "exchangeRate": 7.2,
                        "totalAmount": 100.0,
                        "totalAmountBase": 720.0,
                        "paidAmount": 0.0,
                        "fxGainLossBase": 0.0,
                        "dueDate": "2026-12-30",
                        "status": "CONFIRMED"
                      }
                    ]
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val exporter = GenericRestExporter(
                descriptor = descriptor,
                binding = bindings.getValue("exporter.settlement.orders"),
                objectMapper = ObjectMapper(),
                baseUrl = "http://localhost:${server.address.port}",
            )
            val rows = exporter.query(emptyMap())
            assertThat(rows).hasSize(1)
            val out = ByteArrayOutputStream()
            exporter.render(rows, out)
            val parsed = XlsxReader.readSheet(ByteArrayInputStream(out.toByteArray()))
            assertThat(parsed.headers).contains("结算单号", "币种", "本位币总额")
            assertThat(parsed.rows).hasSize(1)
            assertThat(parsed.rows[0].string("结算单号")).isEqualTo("SO-100")
        } finally {
            server.stop(0)
        }
    }
}
