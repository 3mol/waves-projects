package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.task.excel.XlsxWriter
import cc.miaooo.waves.task.handler.ImportRowResult
import cc.miaooo.waves.task.handler.Violation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal

class GenericRestImporterTest {

    private val binding = ImportBinding("goods.sku", ImportBinding.Endpoint("POST", "/api/sku/single"))

    private fun importer(invoker: RestSaveInvoker) =
        GenericRestImporter(SheetModelRegistryNoop.register(SkuModel::class), binding, invoker)

    @Test
    fun `parse maps headers by name and converts numbers`() {
        val xlsx = buildXlsx(
            headers = listOf("skuCode", "name", "spuCode", "price"),
            rows = listOf(listOf("SKU-A", "Apple", "SPU-1", 12.5)),
        )
        val rows = importer(OkInvoker).parse(ByteArrayInputStream(xlsx))

        assertThat(rows).hasSize(1)
        assertThat(rows[0].converted["price"] as BigDecimal).isEqualByComparingTo(BigDecimal("12.5"))
        assertThat(rows[0].converted["skuCode"]).isEqualTo("SKU-A")
    }

    @Test
    fun `parse reorders columns by name`() {
        val xlsx = buildXlsx(
            headers = listOf("price", "spuCode", "name", "skuCode"),
            rows = listOf(listOf(1.0, "SPU-1", "Apple", "SKU-A")),
        )
        val rows = importer(OkInvoker).parse(ByteArrayInputStream(xlsx))

        assertThat(rows[0].converted["skuCode"]).isEqualTo("SKU-A")
        assertThat(rows[0].converted["price"] as BigDecimal).isEqualByComparingTo(BigDecimal("1"))
    }

    @Test
    fun `parse fails on missing and extra columns`() {
        val missing = buildXlsx(listOf("skuCode", "name", "price"), listOf(listOf("A", "B", 1.0)))
        assertThatThrownBy { importer(OkInvoker).parse(ByteArrayInputStream(missing)) }
            .hasMessageContaining("spuCode")

        val extra = buildXlsx(
            listOf("skuCode", "name", "spuCode", "price", "unknown"),
            listOf(listOf("A", "B", "S", 1.0, "x")),
        )
        assertThatThrownBy { importer(OkInvoker).parse(ByteArrayInputStream(extra)) }
            .hasMessageContaining("unknown")
    }

    @Test
    fun `parse skips template example row`() {
        val xlsx = buildXlsx(
            headers = listOf("skuCode", "name", "spuCode", "price"),
            rows = listOf(
                listOf("SKU-RED-XL", "红色加厚 XL", "SPU-001", "199.00"),  // 与注解 example 全一致
                listOf("SKU-A", "Apple", "SPU-1", 12.5),
            ),
        )
        val rows = importer(OkInvoker).parse(ByteArrayInputStream(xlsx))

        assertThat(rows).hasSize(1)
        assertThat(rows[0].values["skuCode"]).isEqualTo("SKU-A")
    }

    @Test
    fun `validate flags missing fields, bad number and intra-file duplicates`() {
        val rows = listOf(
            row(2, "SKU-A"),
            row(3, skuCode = "SKU-B", price = "abc"),  // 数字转换失败
            row(4, skuCode = ""),       // 必填缺失
            row(5, "SKU-A"),            // businessKey 重复
        )

        val violations = importer(OkInvoker).validate(rows)

        assertThat(violations.map { it.rowIndex }).containsExactlyInAnyOrder(3, 4, 5)
        assertThat(violations.none { it.fatal }).isTrue()
    }

    @Test
    fun `execute posts mapped body and maps outcome`() {
        val invoker = RecordingInvoker()
        val result = importer(invoker).execute(row(2, "SKU-A"))

        assertThat(result).isInstanceOf(ImportRowResult.Success::class.java)
        assertThat(invoker.lastBody).isEqualTo(
            mapOf("skuCode" to "SKU-A", "name" to "Apple", "spuCode" to "SPU-1", "price" to BigDecimal("12.5"))
        )
        assertThat(invoker.lastPath).isEqualTo("/api/sku/single")
    }

    @Test
    fun `execute maps non-200 to failure`() {
        val result = importer(ErrorInvoker).execute(row(2, "SKU-A"))

        assertThat(result).isInstanceOf(ImportRowResult.Failure::class.java)
        assertThat((result as ImportRowResult.Failure).reason).contains("duplicate")
    }

    @Test
    fun `result file support exposes headers and cells`() {
        val importer = importer(OkInvoker)
        val headers = importer.headerNames()!!

        assertThat(headers).containsExactly("skuCode", "name", "spuCode", "price", "失败原因")
        assertThat(importer.rowCells(row(2, "SKU-A"))).containsExactly("SKU-A", "Apple", "SPU-1", "12.5")
    }

    // ---- fixtures ----

    object SheetModelRegistryNoop {
        fun register(k: kotlin.reflect.KClass<*>) = TempRegistry().register(k)
        class TempRegistry : SheetModelRegistry(null, "noop") {
            override fun afterSingletonsInstantiated() = Unit
        }
    }

    @SheetModel(type = "goods.sku", name = "SKU 导入")
    data class SkuModel(
        @SheetField(order = 1, example = "SKU-RED-XL", businessKey = true) val skuCode: String,
        @SheetField(order = 2, example = "红色加厚 XL") val name: String,
        @SheetField(order = 3, example = "SPU-001") val spuCode: String,
        @SheetField(order = 4, dataType = SheetDataType.NUMBER, example = "199.00") val price: BigDecimal,
    )

    private fun row(
        rowIndex: Int,
        skuCode: String = "SKU-A",
        name: String = "Apple",
        spuCode: String = "SPU-1",
        price: String = "12.5",
    ): cc.miaooo.waves.task.sheet.GenericSheetRow {
        val r = GenericSheetRow(
            rowIndex = rowIndex,
            values = mapOf("skuCode" to skuCode, "name" to name, "spuCode" to spuCode, "price" to price),
        )
        r.converted.putAll(r.values)
        price.toBigDecimalOrNull()?.let { r.converted["price"] = it }
            ?: r.errors.put("price", "列「price」值非法：$price 不是数字")
        return r
    }

    private fun buildXlsx(headers: List<String>, rows: List<List<Any?>>): ByteArray {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(out, sheetName = "data", headers = headers) { appender ->
            rows.forEach { appender.addRow(it) }
        }
        return out.toByteArray()
    }

    object OkInvoker : RestSaveInvoker(com.fasterxml.jackson.databind.ObjectMapper(), "http://unused") {
        override fun invoke(endpoint: ImportBinding.Endpoint, body: Map<String, Any?>) =
            SaveOutcome.Ok("SKU-A")
    }

    object ErrorInvoker : RestSaveInvoker(com.fasterxml.jackson.databind.ObjectMapper(), "http://unused") {
        override fun invoke(endpoint: ImportBinding.Endpoint, body: Map<String, Any?>) =
            SaveOutcome.Err("save 接口返回失败: /api/sku code=4001 message=duplicate")
    }

    class RecordingInvoker : RestSaveInvoker(com.fasterxml.jackson.databind.ObjectMapper(), "http://unused") {
        var lastBody: Map<String, Any?>? = null
        var lastPath: String? = null
        override fun invoke(endpoint: ImportBinding.Endpoint, body: Map<String, Any?>): SaveOutcome {
            lastBody = body
            lastPath = endpoint.path
            return SaveOutcome.Ok("SKU-A")
        }
    }
}
