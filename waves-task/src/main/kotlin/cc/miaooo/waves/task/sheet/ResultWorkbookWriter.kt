package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.task.excel.XlsxWriter
import java.io.OutputStream

/**
 * 导入结果文件 writer：原模板列 + 追加「失败原因」列（§6）。
 *
 * 成功行原值回写、原因为空；失败行原值回写 + 原因（一行多错合并，标注阶段）。
 */
object ResultWorkbookWriter {

    data class OutcomeRow(val cells: List<Any?>, val reasons: List<String>)

    fun write(output: OutputStream, headers: List<String>, rows: List<OutcomeRow>) {
        XlsxWriter.write(output, sheetName = "result", headers = headers) { appender ->
            rows.forEach { r -> appender.addRow(r.cells + r.reasons.joinToString("；")) }
        }
    }
}
