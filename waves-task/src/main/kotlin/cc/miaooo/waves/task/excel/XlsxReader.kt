package cc.miaooo.waves.task.excel

import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.ss.usermodel.WorkbookFactory
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date

/**
 * xlsx 读取封装：把整表读成 `List<Map<String, Any?>>`，以表头列名为 key。
 *
 * - 第 1 行视为表头（trim 后非空才计入）。
 * - 数据从第 2 行起；空行（所有单元格都为 blank/string-empty）跳过。
 * - 单元格按类型返回 String/Number/Boolean/LocalDateTime；空白返回 null。
 *
 * 调用方拿到 List<Map> 后自行用 [readHeader] 校验表头 + 反序列化成行模型。
 */
object XlsxReader {

    /** 读第一个 sheet。 */
    fun readSheet(input: InputStream): SheetData {
        WorkbookFactory.create(input).use { wb ->
            val sheet = wb.getSheetAt(0) ?: error("workbook has no sheet")
            return readSheet(wb, sheet)
        }
    }

    /** 读所有 sheet（多 sheet 导入用）。 */
    fun readSheets(input: InputStream): List<SheetData> {
        WorkbookFactory.create(input).use { wb ->
            return (0 until wb.numberOfSheets).map { readSheet(wb, wb.getSheetAt(it)) }
        }
    }

    private fun readSheet(wb: Workbook, sheet: Sheet): SheetData {
        val headerRow = sheet.getRow(0) ?: return SheetData(emptyList(), emptyList())
        val headers = headerRow.cellsOrNull()?.map { cellStringValue(it).trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        val dataRows = (1..sheet.lastRowNum).mapNotNull { rowIndex ->
            val row = sheet.getRow(rowIndex) ?: return@mapNotNull null
            if (isRowBlank(row)) return@mapNotNull null
            val map = headers.indices.associate { colIndex ->
                val headerName = headers.getOrNull(colIndex) ?: "col$colIndex"
                headerName to readCell(row.getCell(colIndex))
            }
            IndexedRow(rowIndex + 1, map)  // xlsx 行号 1-based
        }
        return SheetData(headers, dataRows)
    }

    private fun isRowBlank(row: Row): Boolean {
        return (0 until row.lastCellNum).all { i ->
            val cell = row.getCell(i)
            cell == null || cell.cellType == CellType.BLANK ||
                (cell.cellType == CellType.STRING && cell.stringCellValue.isBlank())
        }
    }

    private fun readCell(cell: Cell?): Any? {
        if (cell == null || cell.cellType == CellType.BLANK) return null
        return when (cell.cellType) {
            CellType.STRING -> cell.stringCellValue.ifEmpty { null }
            CellType.NUMERIC ->
                if (DateUtil.isCellDateFormatted(cell)) toLocalDateTime(cell.dateCellValue)
                else cell.numericCellValue
            CellType.BOOLEAN -> cell.booleanCellValue
            CellType.FORMULA -> {
                when (cell.cachedFormulaResultType) {
                    CellType.STRING -> cell.stringCellValue.ifEmpty { null }
                    CellType.NUMERIC -> cell.numericCellValue
                    CellType.BOOLEAN -> cell.booleanCellValue
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun cellStringValue(cell: Cell): String = when (cell.cellType) {
        CellType.STRING -> cell.stringCellValue
        CellType.NUMERIC -> cell.numericCellValue.toString()
        CellType.BOOLEAN -> cell.booleanCellValue.toString()
        CellType.FORMULA -> cell.cellFormula
        else -> ""
    }

    private fun toLocalDateTime(date: Date): Any {
        val instant = date.toInstant().atZone(ZoneId.systemDefault())
        return if (date.toInstant().atZone(ZoneId.systemDefault()).toLocalTime().second == 0 &&
            date.toInstant().atZone(ZoneId.systemDefault()).toLocalTime().nano == 0
        ) instant.toLocalDate() else instant.toLocalDateTime()
    }
}

private fun Row.cellsOrNull(): List<Cell>? =
    (0 until lastCellNum).map { getCell(it) }

/** 一个 sheet 的读取结果。 */
data class SheetData(
    val headers: List<String>,
    val rows: List<IndexedRow>,
)

/** 带原 xlsx 行号的行数据（行号从 2 起，第 1 行是表头）。 */
data class IndexedRow(
    val rowIndex: Int,
    val values: Map<String, Any?>,
) {
    fun string(field: String): String? = values[field]?.toString()?.takeIf { it.isNotBlank() }
    fun stringOrEmpty(field: String): String = string(field) ?: ""
}

/** 容忍 LocalDate / LocalDateTime 混用的小工具。 */
fun Any.toLocalDateTimeOrNull(): LocalDateTime? = when (this) {
    is LocalDateTime -> this
    is LocalDate -> atStartOfDay()
    is java.util.Date -> toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime()
    else -> null
}
