package cc.miaooo.waves.task.excel

import org.apache.poi.ss.usermodel.CellStyle
import org.apache.poi.ss.usermodel.Font
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.streaming.SXSSFWorkbook
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Date

/**
 * 流式 xlsx writer 封装。SXSSF 默认窗口 100 行，超过后老 row 落盘释放内存。
 *
 * 用法：
 * ```
 * XlsxWriter.write(out, sheetName = "data", headers = listOf("a", "b")) { writer ->
 *     writer.addRow(listOf("v1", "v2"))
 * }
 * ```
 */
object XlsxWriter {

    data class SheetSpec(
        val sheetName: String,
        val headers: List<String>,
        val block: (RowAppender) -> Unit,
    )

    /** 写单个 sheet。headers 决定列；row 顺序与 headers 一致。 */
    fun write(
        output: OutputStream,
        sheetName: String,
        headers: List<String>,
        windowSize: Int = 100,
        block: (RowAppender) -> Unit,
    ) {
        writeSheets(output, listOf(SheetSpec(sheetName, headers, block)), windowSize)
    }

    /** 在同一个工作簿中按序写入多个 sheet。 */
    fun writeSheets(
        output: OutputStream,
        sheets: List<SheetSpec>,
        windowSize: Int = 100,
    ) {
        SXSSFWorkbook(windowSize).use { wb ->
            sheets.forEach { spec ->
                val sheet = wb.createSheet(spec.sheetName)
                writeHeader(wb, sheet, spec.headers)
                val appender = RowAppender(wb, sheet, spec.headers.size)
                spec.block(appender)
            }
            output.use { wb.write(it) }
        }
    }

    private fun writeHeader(wb: Workbook, sheet: Sheet, headers: List<String>) {
        val headerStyle = wb.createCellStyle().apply {
            alignment = HorizontalAlignment.CENTER
        }
        val font = wb.createFont().apply {
            bold = true
        }
        headerStyle.setFont(font)
        val row = sheet.createRow(0)
        headers.forEachIndexed { i, name ->
            val cell = row.createCell(i)
            cell.setCellValue(name)
            cell.cellStyle = headerStyle
        }
    }
}

class RowAppender(
    private val wb: Workbook,
    private val sheet: Sheet,
    private val columnCount: Int,
) {
    private var nextRowNum: Int = 1

    fun addRow(values: List<Any?>) {
        val row = sheet.createRow(nextRowNum++)
        values.forEachIndexed { i, value ->
            if (i >= columnCount) return@forEachIndexed
            writeCell(row.createCell(i), value)
        }
    }

    private fun writeCell(cell: org.apache.poi.ss.usermodel.Cell, value: Any?) {
        when (value) {
            null -> Unit
            is Number -> cell.setCellValue(value.toDouble())
            is Boolean -> cell.setCellValue(value)
            is LocalDateTime -> cell.setCellValue(value)
            is LocalDate -> cell.setCellValue(value)
            is Date -> cell.setCellValue(value)
            is String -> cell.setCellValue(value)
            else -> cell.setCellValue(value.toString())
        }
    }
}
