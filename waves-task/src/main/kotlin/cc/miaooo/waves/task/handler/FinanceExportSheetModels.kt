package cc.miaooo.waves.task.handler

import cc.miaooo.waves.task.sheet.Direction
import cc.miaooo.waves.task.sheet.ExportBinding
import cc.miaooo.waves.task.sheet.ExportSheetBinding
import cc.miaooo.waves.task.sheet.SheetDataType
import cc.miaooo.waves.task.sheet.SheetField
import cc.miaooo.waves.task.sheet.SheetModel
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@SheetModel(type = "exporter.settlement.orders", name = "结算单导出")
data class SettlementOrderExportRow(
    @SheetField(order = 1, header = "结算单号", direction = Direction.EXPORT)
    val settlementOrderCode: String,
    @SheetField(order = 2, header = "方向", direction = Direction.EXPORT)
    val direction: String,
    @SheetField(order = 3, header = "往来方类型", direction = Direction.EXPORT)
    val counterpartyType: String,
    @SheetField(order = 4, header = "往来方编码", direction = Direction.EXPORT)
    val counterpartyCode: String,
    @SheetField(order = 5, header = "往来方名称", required = false, direction = Direction.EXPORT)
    val counterpartyName: String? = null,
    @SheetField(order = 6, header = "币种", direction = Direction.EXPORT)
    val currencyCode: String,
    @SheetField(order = 7, header = "汇率", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val exchangeRate: String,
    @SheetField(order = 8, header = "原币总额", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val totalAmount: String,
    @SheetField(order = 9, header = "本位币总额", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val totalAmountBase: String,
    @SheetField(order = 10, header = "已付原币", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val paidAmount: String,
    @SheetField(order = 11, header = "汇兑损益(本位币)", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val fxGainLossBase: String,
    @SheetField(order = 12, header = "到期日", required = false, dataType = SheetDataType.DATE, direction = Direction.EXPORT)
    val dueDate: String? = null,
    @SheetField(order = 13, header = "状态", direction = Direction.EXPORT)
    val status: String,
)

@SheetModel(type = "exporter.settlement.items", name = "结算明细导出")
data class SettlementItemExportRow(
    @SheetField(order = 1, header = "明细编码", direction = Direction.EXPORT)
    val itemCode: String,
    @SheetField(order = 2, header = "方向", direction = Direction.EXPORT)
    val direction: String,
    @SheetField(order = 3, header = "往来方类型", direction = Direction.EXPORT)
    val counterpartyType: String,
    @SheetField(order = 4, header = "往来方编码", direction = Direction.EXPORT)
    val counterpartyCode: String,
    @SheetField(order = 5, header = "来源类型", direction = Direction.EXPORT)
    val sourceType: String,
    @SheetField(order = 6, header = "来源单号", direction = Direction.EXPORT)
    val sourceCode: String,
    @SheetField(order = 7, header = "币种", direction = Direction.EXPORT)
    val currencyCode: String,
    @SheetField(order = 8, header = "汇率", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val exchangeRate: String,
    @SheetField(order = 9, header = "原币金额", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val amount: String,
    @SheetField(order = 10, header = "本位币金额", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val amountBase: String,
    @SheetField(order = 11, header = "税额", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val taxAmount: String,
    @SheetField(order = 12, header = "归属结算单", required = false, direction = Direction.EXPORT)
    val settlementOrderCode: String? = null,
)

@SheetModel(type = "exporter.settlement.aging", name = "往来账龄导出")
data class SettlementAgingExportRow(
    @SheetField(order = 1, header = "结算单号", direction = Direction.EXPORT)
    val settlementOrderCode: String,
    @SheetField(order = 2, header = "方向", direction = Direction.EXPORT)
    val direction: String,
    @SheetField(order = 3, header = "往来方编码", direction = Direction.EXPORT)
    val counterpartyCode: String,
    @SheetField(order = 4, header = "往来方名称", required = false, direction = Direction.EXPORT)
    val counterpartyName: String? = null,
    @SheetField(order = 5, header = "币种", direction = Direction.EXPORT)
    val currencyCode: String,
    @SheetField(order = 6, header = "到期日", dataType = SheetDataType.DATE, direction = Direction.EXPORT)
    val dueDate: String,
    @SheetField(order = 7, header = "逾期天数", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val overdueDays: String,
    @SheetField(order = 8, header = "账龄区间", direction = Direction.EXPORT)
    val bucket: String,
    @SheetField(order = 9, header = "未付原币", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val unpaidAmount: String,
    @SheetField(order = 10, header = "未付本位币", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val unpaidAmountBase: String,
)

@SheetModel(type = "exporter.inventory.cost-ledger", name = "存货成本凭证导出")
data class InventoryCostLedgerExportRow(
    @SheetField(order = 1, header = "凭证编码", direction = Direction.EXPORT)
    val ledgerCode: String,
    @SheetField(order = 2, header = "仓库编码", direction = Direction.EXPORT)
    val warehouseCode: String,
    @SheetField(order = 3, header = "SKU编码", direction = Direction.EXPORT)
    val skuCode: String,
    @SheetField(order = 4, header = "序列号", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val ledgerSeq: String,
    @SheetField(order = 5, header = "会计期间", direction = Direction.EXPORT)
    val periodKey: String,
    @SheetField(order = 6, header = "凭证类型", direction = Direction.EXPORT)
    val entryType: String,
    @SheetField(order = 7, header = "来源单号", direction = Direction.EXPORT)
    val sourceDocCode: String,
    @SheetField(order = 8, header = "数量变动", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val qtyDelta: String,
    @SheetField(order = 9, header = "成本变动(本位币)", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val costDeltaBase: String,
    @SheetField(order = 10, header = "应用单价", dataType = SheetDataType.NUMBER, direction = Direction.EXPORT)
    val unitCostApplied: String,
    @SheetField(order = 11, header = "操作人", direction = Direction.EXPORT)
    val createdBy: String,
)

@SheetModel(type = "exporter.settlement.reconciliation.summary", name = "对账摘要")
data class ReconciliationSummaryExportRow(
    @SheetField(order = 1, header = "字段", direction = Direction.EXPORT)
    val field: String,
    @SheetField(order = 2, header = "值", direction = Direction.EXPORT)
    val value: String,
)

@SheetModel(type = "exporter.settlement.reconciliation.items", name = "结算明细")
data class ReconciliationItemExportRow(
    @SheetField(order = 1, header = "明细编码", direction = Direction.EXPORT)
    val itemCode: String,
    @SheetField(order = 2, header = "来源类型", direction = Direction.EXPORT)
    val sourceType: String,
    @SheetField(order = 3, header = "来源单号", direction = Direction.EXPORT)
    val sourceCode: String,
    @SheetField(order = 4, header = "SKU", required = false, direction = Direction.EXPORT)
    val skuCode: String? = null,
    @SheetField(order = 5, header = "原币币种", direction = Direction.EXPORT)
    val currencyCode: String,
    @SheetField(order = 6, header = "原币金额", direction = Direction.EXPORT)
    val amount: String,
    @SheetField(order = 7, header = "汇率", direction = Direction.EXPORT)
    val exchangeRate: String,
    @SheetField(order = 8, header = "本位币金额", direction = Direction.EXPORT)
    val amountBase: String,
    @SheetField(order = 9, header = "税额", direction = Direction.EXPORT)
    val taxAmount: String,
    @SheetField(order = 10, header = "备注", required = false, direction = Direction.EXPORT)
    val remark: String? = null,
)

@SheetModel(type = "exporter.settlement.reconciliation.discrepancies", name = "差异核销")
data class ReconciliationDiscrepancyExportRow(
    @SheetField(order = 1, header = "差异编码", direction = Direction.EXPORT)
    val discrepancyCode: String,
    @SheetField(order = 2, header = "关联单号", required = false, direction = Direction.EXPORT)
    val sourceCode: String? = null,
    @SheetField(order = 3, header = "差异类型", direction = Direction.EXPORT)
    val discrepancyType: String,
    @SheetField(order = 4, header = "系统金额", direction = Direction.EXPORT)
    val systemAmount: String,
    @SheetField(order = 5, header = "对方金额", direction = Direction.EXPORT)
    val counterpartyAmount: String,
    @SheetField(order = 6, header = "差额", direction = Direction.EXPORT)
    val diffAmount: String,
    @SheetField(order = 7, header = "处理方式", required = false, direction = Direction.EXPORT)
    val resolution: String? = null,
    @SheetField(order = 8, header = "生成调账明细", required = false, direction = Direction.EXPORT)
    val generatedItemCode: String? = null,
    @SheetField(order = 9, header = "处理说明", required = false, direction = Direction.EXPORT)
    val resolutionNote: String? = null,
    @SheetField(order = 10, header = "处理人", required = false, direction = Direction.EXPORT)
    val resolvedBy: String? = null,
)

@Configuration
class FinanceExportSheetConfig {

    @Bean
    fun settlementOrdersExportBinding(): ExportBinding = ExportBinding(
        type = "exporter.settlement.orders",
        listEndpoint = "/api/settlement-order",
        requiredPermission = "settlement:report:export",
    )

    @Bean
    fun settlementItemsExportBinding(): ExportBinding = ExportBinding(
        type = "exporter.settlement.items",
        listEndpoint = "/api/settlement-item",
        requiredPermission = "settlement:report:export",
    )

    @Bean
    fun settlementAgingExportBinding(): ExportBinding = ExportBinding(
        type = "exporter.settlement.aging",
        listEndpoint = "/api/settlement-order/aging/rows",
        requiredPermission = "settlement:report:export",
    )

    @Bean
    fun inventoryCostLedgerExportBinding(): ExportBinding = ExportBinding(
        type = "exporter.inventory.cost-ledger",
        listEndpoint = "/api/inventory/cost/ledgers",
        requiredPermission = "inventory:cost:read",
    )

    @Bean
    fun settlementReconciliationExportBinding(): ExportBinding = ExportBinding(
        type = "exporter.settlement.reconciliation",
        listEndpoint = "/api/reconciliation-statement/code/{code}/export-view",
        requiredPermissions = listOf("settlement:reconciliation:read", "settlement:report:export"),
        sheets = listOf(
            ExportSheetBinding(
                modelType = "exporter.settlement.reconciliation.summary",
                dataField = "summary",
                sheetName = "对账摘要",
            ),
            ExportSheetBinding(
                modelType = "exporter.settlement.reconciliation.items",
                dataField = "items",
                sheetName = "结算明细",
            ),
            ExportSheetBinding(
                modelType = "exporter.settlement.reconciliation.discrepancies",
                dataField = "discrepancies",
                sheetName = "差异核销",
            ),
        ),
    )
}
