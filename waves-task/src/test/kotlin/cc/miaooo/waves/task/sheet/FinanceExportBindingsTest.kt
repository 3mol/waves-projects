package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.task.excel.XlsxReader
import cc.miaooo.waves.task.handler.FinanceExportSheetConfig
import cc.miaooo.waves.task.handler.InventoryCostLedgerExportRow
import cc.miaooo.waves.task.handler.ReconciliationDiscrepancyExportRow
import cc.miaooo.waves.task.handler.ReconciliationItemExportRow
import cc.miaooo.waves.task.handler.ReconciliationSummaryExportRow
import cc.miaooo.waves.task.handler.SettlementAgingExportRow
import cc.miaooo.waves.task.handler.SettlementItemExportRow
import cc.miaooo.waves.task.handler.SettlementOrderExportRow
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpServer
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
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

    @Test
    fun `registers multi-sheet reconciliation export binding and renders 3-sheet workbook`() {
        val config = FinanceExportSheetConfig()
        val binding = config.settlementReconciliationExportBinding()

        assertThat(binding.type).isEqualTo("exporter.settlement.reconciliation")
        assertThat(binding.listEndpoint).isEqualTo("/api/reconciliation-statement/code/{code}/export-view")
        assertThat(binding.effectiveRequiredPermissions())
            .containsExactly("settlement:reconciliation:read", "settlement:report:export")
        assertThat(binding.sheets.map { it.sheetName })
            .containsExactly("对账摘要", "结算明细", "差异核销")

        val registry = LocalRegistry()
        val summaryDesc = registry.registerDescriptor(ReconciliationSummaryExportRow::class)
        val itemDesc = registry.registerDescriptor(ReconciliationItemExportRow::class)
        val discDesc = registry.registerDescriptor(ReconciliationDiscrepancyExportRow::class)

        // 覆盖 3 个数据模型构造与读取
        val summaryRow = ReconciliationSummaryExportRow("对账单号", "RCS-1")
        assertThat(summaryRow.field).isEqualTo("对账单号")
        assertThat(summaryRow.value).isEqualTo("RCS-1")
        val itemRow = ReconciliationItemExportRow(
            "SI-1", "PURCHASE_INBOUND", "RO-1", "SKU-1", "USD",
            "100.0000", "7.200000", "720.0000", "0.0000", "备注",
        )
        assertThat(itemRow.itemCode).isEqualTo("SI-1")
        val discRow = ReconciliationDiscrepancyExportRow(
            "RCD-1", "RO-1", "PRICE_DIFF", "100.0000", "110.0000", "10.0000",
            "ADJUST_SETTLEMENT", "SI-ADJ-1", "同意调增", "U-1",
        )
        assertThat(discRow.discrepancyCode).isEqualTo("RCD-1")

        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/api/reconciliation-statement/code/RCS-1/export-view") { ex ->
            val body = """
                {
                  "code": 200,
                  "message": "ok",
                  "data": {
                    "statementCode": "RCS-1",
                    "summary": [
                      {"field": "对账单号", "value": "RCS-1"},
                      {"field": "状态", "value": "CONFIRMED"}
                    ],
                    "items": [
                      {
                        "itemCode": "SI-1",
                        "sourceType": "PURCHASE_INBOUND",
                        "sourceCode": "RO-1",
                        "skuCode": "SKU-1",
                        "currencyCode": "USD",
                        "amount": "100.0000",
                        "exchangeRate": "7.200000",
                        "amountBase": "720.0000",
                        "taxAmount": "0.0000",
                        "remark": "测试备注"
                      }
                    ],
                    "discrepancies": []
                  }
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val exporter = MultiSheetRestExporter(
                sheetDescriptors = listOf(
                    summaryDesc to binding.sheets[0],
                    itemDesc to binding.sheets[1],
                    discDesc to binding.sheets[2],
                ),
                binding = binding,
                objectMapper = ObjectMapper(),
                baseUrl = "http://localhost:${server.address.port}",
            )

            val missingParamEx = assertThrows(IllegalArgumentException::class.java) {
                exporter.query(emptyMap())
            }
            assertThat(missingParamEx.message).contains("code")

            val rows = exporter.query(mapOf("code" to "RCS-1"))
            assertThat(rows).hasSize(3) // 2 summary + 1 item + 0 discrepancies

            val out = ByteArrayOutputStream()
            exporter.render(rows, out)
            XSSFWorkbook(ByteArrayInputStream(out.toByteArray())).use { wb ->
                assertThat(wb.numberOfSheets).isEqualTo(3)
                assertThat(wb.getSheetName(0)).isEqualTo("对账摘要")
                assertThat(wb.getSheetName(1)).isEqualTo("结算明细")
                assertThat(wb.getSheetName(2)).isEqualTo("差异核销")

                val summarySheet = wb.getSheetAt(0)
                assertThat(summarySheet.getRow(0).getCell(0).stringCellValue).isEqualTo("字段")
                assertThat(summarySheet.getRow(0).getCell(1).stringCellValue).isEqualTo("值")
                assertThat(summarySheet.lastRowNum).isEqualTo(2)
                assertThat(summarySheet.getRow(1).getCell(1).stringCellValue).isEqualTo("RCS-1")

                val itemSheet = wb.getSheetAt(1)
                assertThat(itemSheet.getRow(0).getCell(0).stringCellValue).isEqualTo("明细编码")
                assertThat(itemSheet.getRow(0).getCell(5).stringCellValue).isEqualTo("原币金额")
                assertThat(itemSheet.lastRowNum).isEqualTo(1)
                assertThat(itemSheet.getRow(1).getCell(0).stringCellValue).isEqualTo("SI-1")
                assertThat(itemSheet.getRow(1).getCell(9).stringCellValue).isEqualTo("测试备注")

                // 空页签仍应输出表头
                val discSheet = wb.getSheetAt(2)
                assertThat(discSheet.getRow(0).getCell(0).stringCellValue).isEqualTo("差异编码")
                assertThat(discSheet.getRow(0).getCell(9).stringCellValue).isEqualTo("处理人")
                assertThat(discSheet.lastRowNum).isEqualTo(0)
            }
        } finally {
            server.stop(0)
        }
    }
}
