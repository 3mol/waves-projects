package cc.miaooo.waves.test.common

import cc.miaooo.waves.common.exception.BusinessException
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

class TestClientTest {

    private lateinit var server: HttpServer
    private lateinit var client: TestClient
    private val handlers = ConcurrentHashMap<String, (HttpExchange) -> Pair<Int, String>>()

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val pathWithQuery = buildString {
                append(ex.requestURI.rawPath)
                ex.requestURI.rawQuery?.let { append('?').append(it) }
            }
            val key = "${ex.requestMethod} $pathWithQuery"
            val handler = handlers[key] ?: handlers["${ex.requestMethod} ${ex.requestURI.rawPath}"]
            val (status, body) = if (handler != null) {
                handler(ex)
            } else {
                404 to """{"code":404,"message":"not found: $key"}"""
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        client = TestClient("http://127.0.0.1:${server.address.port}")
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `get, post, put Unit, and delete Unit unwrap ResponseDto envelopes`() {
        handlers["GET /api/inv"] = {
            200 to """{"code":200,"message":"success","data":{"warehouseCode":"WH-1","skuCode":"SKU-1","availableQty":42,"lockedQty":5}}"""
        }
        handlers["POST /api/echo"] = { ex ->
            val req = ex.requestBody.readAllBytes().toString(Charsets.UTF_8)
            200 to """{"code":200,"message":"success","data":$req}"""
        }
        handlers["PUT /api/action"] = {
            200 to """{"code":200,"message":"success","data":null}"""
        }
        handlers["DELETE /api/item/1"] = {
            200 to """{"code":200,"message":"success","data":null}"""
        }

        val inv = client.get<InventoryResponse>("/api/inv")
        assertThat(inv.warehouseCode).isEqualTo("WH-1")
        assertThat(inv.availableQty).isEqualTo(42)
        assertThat(inv.lockedQty).isEqualTo(5)

        val echoed = client.post<Map<String, Any>>("/api/echo", mapOf("hello" to "world"))
        assertThat(echoed["hello"]).isEqualTo("world")

        client.put<Unit>("/api/action")
        client.delete<Unit>("/api/item/1")
    }

    @Test
    fun `getPage and getList deserialize strongly typed generic elements`() {
        handlers["GET /api/tx?warehouseCode=WH-1"] = {
            200 to """
                {
                  "code": 200,
                  "message": "success",
                  "data": {
                    "content": [
                      {"id": 10, "warehouseCode": "WH-1", "skuCode": "SKU-A", "txType": "PURCHASE_INBOUND", "quantity": 15}
                    ],
                    "total": 1,
                    "page": 0,
                    "size": 20
                  }
                }
            """.trimIndent()
        }
        handlers["GET /api/items"] = {
            200 to """
                {
                  "code": 200,
                  "message": "success",
                  "data": [
                    {"warehouseCode": "WH-1", "skuCode": "SKU-A", "availableQty": 10},
                    {"warehouseCode": "WH-2", "skuCode": "SKU-B", "availableQty": 20}
                  ]
                }
            """.trimIndent()
        }

        val page = client.getPage<InventoryTransactionResponse>("/api/tx?warehouseCode=WH-1")
        assertThat(page.total).isEqualTo(1L)
        assertThat(page.content).hasSize(1)
        assertThat(page.content[0]).isInstanceOf(InventoryTransactionResponse::class.java)
        assertThat(page.content[0].warehouseCode).isEqualTo("WH-1")
        assertThat(page.content[0].quantity).isEqualTo(15)

        val list = client.getList<InventoryResponse>("/api/items")
        assertThat(list).hasSize(2)
        assertThat(list[0]).isInstanceOf(InventoryResponse::class.java)
        assertThat(list[1].skuCode).isEqualTo("SKU-B")
    }

    @Test
    fun `getAllPages traverses multiple pages and preserves existing query params`() {
        handlers["GET /api/paged?flag=true&page=0&size=2"] = {
            200 to """
                {
                  "code": 200,
                  "message": "success",
                  "data": {
                    "content": [
                      {"warehouseCode": "WH-1", "skuCode": "S1", "availableQty": 1},
                      {"warehouseCode": "WH-1", "skuCode": "S2", "availableQty": 2}
                    ],
                    "total": 3,
                    "page": 0,
                    "size": 2
                  }
                }
            """.trimIndent()
        }
        handlers["GET /api/paged?flag=true&page=1&size=2"] = {
            200 to """
                {
                  "code": 200,
                  "message": "success",
                  "data": {
                    "content": [
                      {"warehouseCode": "WH-1", "skuCode": "S3", "availableQty": 3}
                    ],
                    "total": 3,
                    "page": 1,
                    "size": 2
                  }
                }
            """.trimIndent()
        }

        val all = client.getAllPages<InventoryResponse>("/api/paged?flag=true", pageSize = 2)
        assertThat(all.map { it.skuCode }).containsExactly("S1", "S2", "S3")
    }

    @Test
    fun `getOrNull returns value on 200 and null on business error or null data`() {
        handlers["GET /api/found"] = {
            200 to """{"code":200,"message":"success","data":{"warehouseCode":"WH-1","skuCode":"SKU-1","availableQty":7}}"""
        }
        handlers["GET /api/missing"] = {
            200 to """{"code":5003,"message":"not found","data":null}"""
        }
        handlers["GET /api/empty"] = {
            200 to """{"code":200,"message":"success","data":null}"""
        }

        val found = client.getOrNull<InventoryResponse>("/api/found")
        assertThat(found).isNotNull
        assertThat(found!!.availableQty).isEqualTo(7)

        assertThat(client.getOrNull<InventoryResponse>("/api/missing")).isNull()
        assertThat(client.getOrNull<InventoryResponse>("/api/empty")).isNull()
    }

    @Test
    fun `assertErrorCode validates business code and reports url, status, and body on failures`() {
        handlers["POST /api/fail"] = {
            200 to """{"code":5004,"message":"可用库存不足","data":null}"""
        }
        handlers["POST /api/ok"] = {
            200 to """{"code":200,"message":"success","data":{"ok":true}}"""
        }
        handlers["GET /api/boom"] = {
            500 to """{"error":"internal server failure"}"""
        }

        val err = assertErrorCode(BusinessException.INSUFFICIENT_AVAILABLE) {
            client.post<Unit>("/api/fail", mapOf("qty" to 999))
        }
        assertThat(err.businessCode).isEqualTo(BusinessException.INSUFFICIENT_AVAILABLE)
        assertThat(err.httpStatus).isEqualTo(200)
        assertThat(err.url).endsWith("/api/fail")
        assertThat(err.responseBody).contains("可用库存不足")

        assertThatThrownBy {
            assertErrorCode(BusinessException.ADJUSTMENT_FAILED) {
                client.post<Unit>("/api/fail", emptyMap<String, Any>())
            }
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("5011")
            .hasMessageContaining("5004")

        assertThatThrownBy {
            assertErrorCode(BusinessException.INSUFFICIENT_AVAILABLE) {
                client.post<Map<String, Any>>("/api/ok", emptyMap<String, Any>())
            }
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("succeeded")

        assertThatThrownBy {
            client.get<Map<String, Any>>("/api/boom")
        }.isInstanceOf(TestClientError::class.java)
            .hasMessageContaining("/api/boom")
            .hasMessageContaining("HTTP 500")
            .hasMessageContaining("internal server failure")
    }
}
