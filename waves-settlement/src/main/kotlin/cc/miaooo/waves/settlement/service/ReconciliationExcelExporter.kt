package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.settlement.entity.ReconciliationStatement
import cc.miaooo.waves.settlement.entity.SettlementItem
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayOutputStream

/**
 * 单张对账单 `.xlsx` 导出器（3 个页签：对账摘要 / 结算明细 / 差异核销）。
 */
object ReconciliationExcelExporter {

    fun export(statement: ReconciliationStatement, items: List<SettlementItem>): ByteArray {
        XSSFWorkbook().use { wb ->
            // Sheet 1: 对账摘要
            val summary = wb.createSheet("对账摘要")
            val summaryRows = listOf(
                "对账单号" to statement.statementCode,
                "结算单号" to statement.settlementOrderCode,
                "方向" to statement.direction.name,
                "往来方类型" to statement.counterpartyType.name,
                "往来方编码" to statement.counterpartyCode,
                "往来方名称" to statement.counterpartyName,
                "币种" to statement.currencyCode,
                "周期开始" to statement.periodStart.toString(),
                "周期结束" to statement.periodEnd.toString(),
                "系统金额" to statement.systemAmount.toPlainString(),
                "对方确认金额" to (statement.counterpartyAmount?.toPlainString() ?: ""),
                "差异金额" to statement.discrepancyAmount.toPlainString(),
                "状态" to statement.status.name,
            )
            summaryRows.forEachIndexed { idx, (k, v) ->
                val row = summary.createRow(idx)
                row.createCell(0).setCellValue(k)
                row.createCell(1).setCellValue(v)
            }

            // Sheet 2: 结算明细
            val itemSheet = wb.createSheet("结算明细")
            val itemHeaders = listOf("明细编码", "来源类型", "来源单号", "SKU", "原币币种", "原币金额", "汇率", "本位币金额", "税额", "备注")
            itemSheet.createRow(0).also { h ->
                itemHeaders.forEachIndexed { i, title -> h.createCell(i).setCellValue(title) }
            }
            items.forEachIndexed { idx, item ->
                val row = itemSheet.createRow(idx + 1)
                row.createCell(0).setCellValue(item.itemCode)
                row.createCell(1).setCellValue(item.sourceType.name)
                row.createCell(2).setCellValue(item.sourceCode)
                row.createCell(3).setCellValue(item.skuCode.orEmpty())
                row.createCell(4).setCellValue(item.currencyCode)
                row.createCell(5).setCellValue(item.amount.toPlainString())
                row.createCell(6).setCellValue(item.exchangeRate.toPlainString())
                row.createCell(7).setCellValue(item.amountBase.toPlainString())
                row.createCell(8).setCellValue(item.taxAmount.toPlainString())
                row.createCell(9).setCellValue(item.remark.orEmpty())
            }

            // Sheet 3: 差异核销
            val diffSheet = wb.createSheet("差异核销")
            val diffHeaders = listOf("差异编码", "关联单号", "差异类型", "系统金额", "对方金额", "差额", "处理方式", "生成调账明细", "处理说明", "处理人")
            diffSheet.createRow(0).also { h ->
                diffHeaders.forEachIndexed { i, title -> h.createCell(i).setCellValue(title) }
            }
            statement.discrepancies.forEachIndexed { idx, d ->
                val row = diffSheet.createRow(idx + 1)
                row.createCell(0).setCellValue(d.discrepancyCode)
                row.createCell(1).setCellValue(d.sourceCode.orEmpty())
                row.createCell(2).setCellValue(d.discrepancyType.name)
                row.createCell(3).setCellValue(d.systemAmount.toPlainString())
                row.createCell(4).setCellValue(d.counterpartyAmount.toPlainString())
                row.createCell(5).setCellValue(d.diffAmount.toPlainString())
                row.createCell(6).setCellValue(d.resolution?.name.orEmpty())
                row.createCell(7).setCellValue(d.generatedItemCode.orEmpty())
                row.createCell(8).setCellValue(d.resolutionNote.orEmpty())
                row.createCell(9).setCellValue(d.resolvedBy.orEmpty())
            }

            val out = ByteArrayOutputStream()
            wb.write(out)
            return out.toByteArray()
        }
    }
}
