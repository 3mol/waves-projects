package cc.miaooo.waves.task.sheet

import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.util.CellRangeAddressList
import org.apache.poi.xssf.streaming.SXSSFWorkbook
import java.io.OutputStream

/**
 * 模板 xlsx 生成：第 1 行表头（加粗 + 冻结），第 2 行示例行（§8.2 已定决策：
 * 不用批注），enum/DICT 列写 Excel 下拉校验。
 */
object TemplateXlsxWriter {

    fun write(output: OutputStream, descriptor: TemplateDescriptor) {
        val columns = descriptor.importColumns
        SXSSFWorkbook().use { wb ->
            val sheet = wb.createSheet(descriptor.name.take(28))
            val headerStyle = wb.createCellStyle().apply { alignment = HorizontalAlignment.CENTER }
            val bold = wb.createFont().apply { bold = true }
            headerStyle.setFont(bold)
            val exampleStyle = wb.createCellStyle().apply {
                val font = wb.createFont().apply { italic = true }
                setFont(font)
            }

            val headerRow = sheet.createRow(0)
            val exampleRow = sheet.createRow(1)
            columns.forEachIndexed { i, col ->
                headerRow.createCell(i).apply {
                    setCellValue(col.header)
                    cellStyle = headerStyle
                }
                if (col.example.isNotEmpty()) {
                    exampleRow.createCell(i).apply {
                        setCellValue(col.example)
                        cellStyle = exampleStyle
                    }
                }
            }

            // enum 列：下拉数据校验（第 2 行起 1000 行）
            columns.forEachIndexed { i, col ->
                if (!col.isEnum) return@forEachIndexed
                val values = col.enumValues!!.map { it.second }.toTypedArray()
                if (values.isEmpty()) return@forEachIndexed
                val helper = sheet.dataValidationHelper
                val constraint = helper.createExplicitListConstraint(values)
                sheet.addValidationData(helper.createValidation(constraint, CellRangeAddressList(1, 1000, i, i)))
            }

            sheet.createFreezePane(0, 1)
            output.use { wb.write(it) }
        }
    }
}
