package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.task.excel.SheetData
import cc.miaooo.waves.task.excel.XlsxReader
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress

class GenericRestExporterTest {

    private lateinit var server: HttpServer

    @AfterEach
    fun tearDown() {
        runCatching { server.stop(0) }
    }

    @Test
    fun `query pulls list endpoint page by page and render maps fields to headers`() {
        val served = mutableListOf<Int>()   // 记录被请求的 page
        server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/api/sku") { exchange ->
            val page = exchange.requestURI.query.substringAfter("page=").substringBefore('&').toInt()
            val keyword = exchange.requestURI.query.substringAfter("keyword=", "").substringBefore('&')
            served += page
            val items = if (page == 0) {
                """
                {"code":200,"data":{"total":3,"items":[
                  {"skuCode":"SKU-A","name":"Apple","spuCode":"SPU-1","price":12.5},
                  {"skuCode":"SKU-B","name":"Banana","spuCode":"SPU-2","price":0.5}
                ]}}
                """.trimIndent()
            } else {
                """{"code":200,"data":{"total":3,"items":[
                  {"skuCode":"SKU-C","name":"Cherry","spuCode":"SPU-1","price":3.0}
                ]}}""".trimIndent()
            }
            check(keyword == "A") { "keyword param expected, got $keyword" }
            val bytes = items.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val port = server.address.port

        val descriptor = RegistryFixture.register(SkuModel::class)
        val binding = ExportBinding(type = descriptor.type, listEndpoint = "/api/sku", pageSize = 2)
        val exporter = GenericRestExporter(descriptor, binding, ObjectMapper(), "http://localhost:$port")

        val rows = exporter.query(mapOf("keyword" to "A"))
        assertThat(rows).hasSize(3)
        assertThat(served).containsExactly(0, 1)

        val out = ByteArrayOutputStream()
        exporter.render(rows, out)
        val sheet: SheetData = XlsxReader.readSheet(ByteArrayInputStream(out.toByteArray()))
        assertThat(sheet.headers).containsExactly("skuCode", "name", "spuCode", "price")
        assertThat(sheet.rows).hasSize(3)
        assertThat(sheet.rows[0].string("skuCode")).isEqualTo("SKU-A")
        assertThat(sheet.rows[0].values["price"]).isEqualTo(12.5)
        assertThat(sheet.rows[2].string("skuCode")).isEqualTo("SKU-C")
    }

    object RegistryFixture {
        fun register(k: kotlin.reflect.KClass<*>) = TempRegistry().register(k)
        class TempRegistry : SheetModelRegistry(null, "noop") {
            override fun afterSingletonsInstantiated() = Unit
        }
    }

    @SheetModel(type = "goods.sku", name = "SKU 导出")
    data class SkuModel(
        @SheetField(order = 1) val skuCode: String,
        @SheetField(order = 2) val name: String,
        @SheetField(order = 3) val spuCode: String,
        @SheetField(order = 4, dataType = SheetDataType.NUMBER) val price: java.math.BigDecimal,
    )
}
