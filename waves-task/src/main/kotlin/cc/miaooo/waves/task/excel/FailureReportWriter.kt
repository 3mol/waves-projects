package cc.miaooo.waves.task.excel

import java.io.OutputStream

/**
 * 失败报告 writer：固定 5 列 `rowIndex / field / stage / raw / reason`。
 *
 * 调用方累积 [Record] 后调用 [write]，报告 xlsx 独立于产物，业务方可直接下载排查。
 */
object FailureReportWriter {

    private val HEADERS = listOf("rowIndex", "field", "stage", "raw", "reason")

    fun write(output: OutputStream, records: List<Record>) {
        XlsxWriter.write(output, sheetName = "failures", headers = HEADERS) { appender ->
            records.forEach { r ->
                appender.addRow(
                    listOf(
                        if (r.rowIndex >= 0) r.rowIndex.toString() else "-1",
                        r.field ?: "-",
                        r.stage.name,
                        r.raw ?: "-",
                        r.reason,
                    ),
                )
            }
        }
    }

    data class Record(
        val rowIndex: Int,                       // -1 表示批级问题
        val field: String?,
        val stage: Stage,
        val raw: String?,                        // 原始行 JSON 序列化
        val reason: String,
    )

    enum class Stage { VALIDATE, EXECUTE }
}
