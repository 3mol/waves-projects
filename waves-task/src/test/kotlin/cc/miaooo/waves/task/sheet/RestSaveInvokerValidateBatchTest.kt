package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.common.exception.BusinessException
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress

@Tag("task")
class RestSaveInvokerValidateBatchTest {

    private val objectMapper = ObjectMapper()
    private val servers = mutableListOf<HttpServer>()

    @AfterEach
    fun tearDown() {
        servers.forEach { it.stop(0) }
        servers.clear()
    }

    /** 起一个临时 HTTP 桩：handler 返回响应体字符串（固定 HTTP 200 JSON）。 */
    private fun stub(handler: (requestBody: String) -> String): String {
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        servers += server
        server.createContext("/api/sku/validate-batch") { exchange ->
            val request = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val resp = handler(request).toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        return "http://localhost:${server.address.port}"
    }

    private val endpoint = ImportBinding.Endpoint("POST", "/api/sku/validate-batch")

    private val bodies = listOf(
        mapOf("skuCode" to "SKU-A", "spuCode" to "SPU-1"),
        mapOf("skuCode" to "SKU-B", "spuCode" to "SPU-1"),
    )

    @Test
    @DisplayName("批量校验：data 与 items 等长同序映射为 RowCheck，请求体为 {items:[...]}")
    fun shouldMapRowsInOrder() {
        var capturedRequest = ""
        val baseUrl = stub { req ->
            capturedRequest = req
            """{"code":200,"message":"ok","data":[{"ok":false,"message":"SKU编码已存在: SKU-A"},{"ok":true}]}"""
        }
        val invoker = RestSaveInvoker(objectMapper, baseUrl)

        val checks = invoker.validateBatch(endpoint, bodies)

        assertThat(capturedRequest).contains("\"items\"").contains("SKU-A")
        assertThat(checks).hasSize(2)
        assertThat(checks[0].ok).isFalse()
        assertThat(checks[0].message).isEqualTo("SKU编码已存在: SKU-A")
        assertThat(checks[1].ok).isTrue()
        assertThat(checks[1].message).isNull()
    }

    @Test
    @DisplayName("批量校验：业务 code 非 200 抛 7006（不能把调用失败当校验通过）")
    fun shouldThrowOnNon200BusinessCode() {
        val baseUrl = stub { """{"code":500,"message":"internal"}""" }
        val invoker = RestSaveInvoker(objectMapper, baseUrl)

        assertThatThrownBy { invoker.validateBatch(endpoint, bodies) }
            .isInstanceOf(BusinessException::class.java)
            .hasMessageContaining("校验接口返回失败")
    }

    @Test
    @DisplayName("批量校验：返回行数与 items 不符抛 7006（等长同序是对位行的契约）")
    fun shouldThrowOnLengthMismatch() {
        val baseUrl = stub { """{"code":200,"message":"ok","data":[{"ok":true}]}""" }
        val invoker = RestSaveInvoker(objectMapper, baseUrl)

        assertThatThrownBy { invoker.validateBatch(endpoint, bodies) }
            .isInstanceOf(BusinessException::class.java)
            .hasMessageContaining("行数不符")
    }
}
