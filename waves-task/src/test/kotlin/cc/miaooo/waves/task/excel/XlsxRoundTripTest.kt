package cc.miaooo.waves.task.excel

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class XlsxRoundTripTest {

    @Test
    fun `write then read preserves headers and values`() {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(out, sheetName = "data", headers = listOf("skuCode", "name", "price")) { w ->
            w.addRow(listOf("SKU-A", "Apple", 12.5))
            w.addRow(listOf("SKU-B", "Banana", 0.5))
        }

        val sheet = XlsxReader.readSheet(ByteArrayInputStream(out.toByteArray()))
        assertThat(sheet.headers).containsExactly("skuCode", "name", "price")
        assertThat(sheet.rows).hasSize(2)
        assertThat(sheet.rows[0].string("skuCode")).isEqualTo("SKU-A")
        assertThat(sheet.rows[0].string("name")).isEqualTo("Apple")
        assertThat(sheet.rows[0].values["price"]).isEqualTo(12.5)
        assertThat(sheet.rows[1].string("skuCode")).isEqualTo("SKU-B")
    }

    @Test
    fun `blank rows are skipped`() {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(out, "data", listOf("a")) { w ->
            w.addRow(listOf("x"))
            w.addRow(listOf(""))        // 整行空字符串 → 视为空行跳过
            w.addRow(listOf("y"))
        }

        val sheet = XlsxReader.readSheet(ByteArrayInputStream(out.toByteArray()))
        assertThat(sheet.rows).hasSize(2)
        assertThat(sheet.rows.map { it.string("a") }).containsExactly("x", "y")
    }

    @Test
    fun `FailureReportWriter round-trip`() {
        val records = listOf(
            FailureReportWriter.Record(
                rowIndex = 3,
                field = "skuCode",
                stage = FailureReportWriter.Stage.VALIDATE,
                raw = """{"skuCode":"X"}""",
                reason = "为空",
            ),
            FailureReportWriter.Record(
                rowIndex = 5,
                field = null,
                stage = FailureReportWriter.Stage.EXECUTE,
                raw = null,
                reason = "remote 500",
            ),
        )
        val out = ByteArrayOutputStream()
        FailureReportWriter.write(out, records)

        val sheet = XlsxReader.readSheet(ByteArrayInputStream(out.toByteArray()))
        assertThat(sheet.headers).containsExactly(
            "rowIndex", "field", "stage", "raw", "reason",
        )
        assertThat(sheet.rows).hasSize(2)
        assertThat(sheet.rows[0].string("reason")).isEqualTo("为空")
        assertThat(sheet.rows[1].string("stage")).isEqualTo("EXECUTE")
    }
}
