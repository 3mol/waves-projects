package cc.miaooo.waves.task

import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit

/**
 * 导入全链路端到端（in-memory 仓储 + HttpServer 桩替代 goods）：
 * import-rows 创建任务 → 异步执行 validate+precheck → 整单闸门（任意违规不导入）
 * → 行级明细轮询 → 修正后重导 → SUCCESS。
 *
 * goods 侧契约（validate-batch 与 save 共用校验规则的 DRY 语义）由桩模拟：
 * SKU-DUP 已存在、其余通过；save 一律成功。
 */
@SpringBootTest(properties = [
    "spring.autoconfigure.exclude=" +
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
        "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration," +
        "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration," +
        "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
])
@AutoConfigureMockMvc
@Tag("task")
class ImportFlowWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @TestConfiguration
    class NoDatabaseConfig {
        /** 无 DataSource 时的空事务管理器：@Transactional 只做 begin/commit 空操作（同 goods 既有测试模式）。 */
        @Bean
        fun testTransactionManager(): PlatformTransactionManager =
            object : AbstractPlatformTransactionManager() {
                override fun doGetTransaction(): Any = Any()
                override fun doBegin(transaction: Any, definition: TransactionDefinition) {}
                override fun doCommit(status: DefaultTransactionStatus) {}
                override fun doRollback(status: DefaultTransactionStatus) {}
            }

        /** 用 HttpServer 桩顶替真实 goods：RestSaveInvoker 的出网基址指向桩。 */
        @Bean
        @Primary
        fun stubSaveInvoker(): cc.miaooo.waves.task.sheet.RestSaveInvoker {
            val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
            val port = server.address.port
            server.createContext("/api/sku/validate-batch") { exchange ->
                val request = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                val items = request.split("\"skuCode\":\"").drop(1).map { it.substringBefore('"') }
                val data = items.joinToString(prefix = "[", postfix = "]") { code ->
                    if (code == "SKU-DUP") """{"ok":false,"message":"SKU编码已存在: $code"}"""
                    else """{"ok":true}"""
                }
                respond(exchange, """{"code":200,"message":"ok","data":$data}""")
            }
            server.createContext("/api/sku/single") { exchange ->
                exchange.requestBody.readBytes()
                respond(exchange, """{"code":200,"message":"ok","data":{"id":1}}""")
            }
            server.start()
            Runtime.getRuntime().addShutdownHook(Thread { server.stop(0) })
            return cc.miaooo.waves.task.sheet.RestSaveInvoker(
                com.fasterxml.jackson.databind.ObjectMapper(), "http://localhost:$port",
            )
        }

        private fun respond(exchange: com.sun.net.httpserver.HttpExchange, body: String) {
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
    }

    @Test
    @DisplayName("全链路：预检查违规触发整单闸门 → 行级明细可见原因 → 修正重导全部成功")
    fun importFlowPrecheckGateThenRetrySucceeds() {
        // 第 1 单：3 行违规（表内重复 / 远端已存在 / 必填缺失）+ 1 行正常 → 整单禁止导入
        val badRows = """
            {"type":"importer.goods.sku","rows":[
              {"skuCode":"SKU-NEW-1","name":"甲","spuCode":"SPU-1","price":"10"},
              {"skuCode":"SKU-DUP","name":"乙","spuCode":"SPU-1","price":"20"},
              {"skuCode":"SKU-DUP","name":"丙","spuCode":"SPU-1","price":"30"},
              {"skuCode":"","name":"丁","spuCode":"SPU-1","price":"40"}
            ]}
        """.trimIndent()
        val firstTask = importRows(badRows)

        await().atMost(10, TimeUnit.SECONDS).untilAsserted {
            val task = taskOf(firstTask)
            assertThat(task.getValue("status")).isEqualTo("FAILED")
            assertThat(task.getValue("errorMessage")).contains("预检查未过")
        }

        // 行级明细：违规 3 行 SKIPPED（各带原因），正常行 CHECKED（未导入）
        val rows = rowsOf(firstTask)
        assertThat(rows).hasSize(4)
        val byIndex = rows.associateBy { it.getValue("rowIndex") }
        assertThat(statusOf(byIndex, 2)).isEqualTo("CHECKED")
        assertThat(statusOf(byIndex, 3)).isEqualTo("SKIPPED")
        assertThat(statusOf(byIndex, 4)).isEqualTo("SKIPPED")
        assertThat(statusOf(byIndex, 5)).isEqualTo("SKIPPED")
        assertThat(reasonOf(byIndex, 4)).contains("文件内重复")
        assertThat(reasonOf(byIndex, 3)).contains("SKU编码已存在: SKU-DUP")
        assertThat(reasonOf(byIndex, 5)).contains("必填")
        // 行数据 payload 可回填编辑表格
        assertThat(payloadOf(byIndex, 2)).contains("SKU-NEW-1")

        // 第 2 单：修正后仅未成功行重导 → 全部 SUCCESS
        val retryRows = """
            {"type":"importer.goods.sku","rows":[
              {"skuCode":"SKU-NEW-1","name":"甲","spuCode":"SPU-1","price":"10"},
              {"skuCode":"SKU-NEW-2","name":"乙","spuCode":"SPU-1","price":"20"}
            ]}
        """.trimIndent()
        val secondTask = importRows(retryRows)

        await().atMost(10, TimeUnit.SECONDS).untilAsserted {
            assertThat(taskOf(secondTask).getValue("status")).isEqualTo("SUCCESS")
        }
        val retryRowList = rowsOf(secondTask)
        assertThat(retryRowList).hasSize(2)
        assertThat(retryRowList.all { it.getValue("status") == "SUCCESS" }).isTrue()
    }

    // ---- helpers ----

    private fun importRows(body: String): String {
        val resp = mockMvc.perform(
            post("/api/task/import-rows").contentType(MediaType.APPLICATION_JSON).content(body),
        ).andExpect(status().isOk).andReturn().response.contentAsString
        return objectMapper.readTree(resp).path("data").path("taskCode").asText()
    }

    private fun taskOf(taskCode: String): Map<String, String> {
        val resp = mockMvc.perform(get("/api/task/$taskCode")).andReturn().response.contentAsString
        val node = objectMapper.readTree(resp).path("data")
        return mapOf(
            "status" to node.path("status").asText(),
            "errorMessage" to node.path("errorMessage").asText(""),
        )
    }

    private fun rowsOf(taskCode: String): List<Map<String, String>> {
        val resp = mockMvc.perform(get("/api/task/$taskCode/rows")).andReturn().response.contentAsString
        val data = objectMapper.readTree(resp).path("data")
        return data.map { node ->
            mapOf(
                "rowIndex" to node.path("rowIndex").asText(),
                "status" to node.path("status").asText(),
                "errorMessage" to node.path("errorMessage").asText(""),
                "payload" to node.path("payload").asText(""),
            )
        }
    }

    private fun statusOf(byIndex: Map<String, Map<String, String>>, rowIndex: Int): String =
        byIndex.getValue(rowIndex.toString()).getValue("status")

    private fun reasonOf(byIndex: Map<String, Map<String, String>>, rowIndex: Int): String =
        byIndex.getValue(rowIndex.toString()).getValue("errorMessage")

    private fun payloadOf(byIndex: Map<String, Map<String, String>>, rowIndex: Int): String =
        byIndex.getValue(rowIndex.toString()).getValue("payload")
}
