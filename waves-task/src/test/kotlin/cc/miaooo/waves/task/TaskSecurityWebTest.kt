package cc.miaooo.waves.task

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import cc.miaooo.waves.task.sheet.ImportBinding
import cc.miaooo.waves.task.sheet.RestSaveInvoker
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

@SpringBootTest(
    properties = [
        "spring.autoconfigure.exclude=" +
            "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
            "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration," +
            "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration," +
            "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "waves.auth.enforce=true",
        "waves.auth.require-annotation-by-default=true",
        "waves.auth.permission-report.enabled=false",
    ],
)
@AutoConfigureMockMvc
class TaskSecurityWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var authProperties: WavesAuthProperties

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Test
    fun `template import and descriptor enforce both task permission and business template permission`() {
        val body = """{"type":"importer.goods.sku","rows":[{"skuCode":"S-1","name":"测试","spuCode":"SPU-1","price":"10"}]}"""

        mockMvc.perform(post("/api/task/import-rows").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized)

        val onlyTaskPermHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-TASK-ONLY",
                username = "taskonly",
                roles = setOf("CUSTOM"),
                permissions = setOf("task:import:create"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/task/import-rows")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, onlyTaskPermHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.code").value(403))

        mockMvc.perform(
            get("/api/task/template/importer.goods.sku")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, onlyTaskPermHeader),
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.code").value(403))

        val bothPermsHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-SKU-IMP",
                username = "skuimp",
                roles = setOf("CUSTOM"),
                permissions = setOf("task:import:create", "goods:sku:write"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            get("/api/task/template/importer.goods.sku")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, bothPermsHeader),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))

        mockMvc.perform(
            post("/api/task/import-rows")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, bothPermsHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
    }

    @Test
    fun `viewer can read template list and readable template descriptor while import endpoints remain forbidden`() {
        val viewerHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-VIEWER",
                username = "viewer",
                roles = setOf("VIEWER"),
                permissions = setOf("task:job:read", "goods:sku:read"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(get("/api/task/template").header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))

        mockMvc.perform(
            get("/api/task/template/importer.goods.sku")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))

        mockMvc.perform(
            get("/api/task/template/importer.goods.sku/file")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader),
        )
            .andExpect(status().isForbidden)

        val body = """{"type":"importer.goods.sku","rows":[{"skuCode":"S-1","name":"测试","spuCode":"SPU-1","price":"10"}]}"""
        mockMvc.perform(
            post("/api/task/import-rows")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )
            .andExpect(status().isForbidden)

        val jobReadOnlyHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-JOB-ONLY",
                username = "jobonly",
                roles = setOf("CUSTOM"),
                permissions = setOf("task:job:read"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(get("/api/task/template").header(AuthHeaders.HEADER_AUTH_CONTEXT, jobReadOnlyHeader))
            .andExpect(status().isOk)

        mockMvc.perform(
            get("/api/task/template/importer.goods.sku")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, jobReadOnlyHeader),
        )
            .andExpect(status().isForbidden)
    }

    @Test
    fun `reconciliation export enforces task export permission and any settlement read or export permission`() {
        val body = """{"type":"exporter.settlement.reconciliation","paramsJson":"{\"code\":\"RCS-1\"}"}"""

        mockMvc.perform(post("/api/task/export").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized)

        val onlyTaskExportHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-EXP-ONLY",
                username = "exponly",
                roles = setOf("CUSTOM"),
                permissions = setOf("task:export:create"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/task/export")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, onlyTaskExportHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.code").value(403))

        val reconReadHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-RECON-READ",
                username = "reconread",
                roles = setOf("CUSTOM"),
                permissions = setOf("task:export:create", "settlement:reconciliation:read"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/task/export")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, reconReadHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))

        val reportExportHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-REPORT-EXP",
                username = "reportexp",
                roles = setOf("CUSTOM"),
                permissions = setOf("task:export:create", "settlement:report:export"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/task/export")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, reportExportHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
    }

    @Test
    fun `RestSaveInvoker signs X-Waves-Internal-Token on outbound requests`() {
        val capturedToken = AtomicReference<String?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/sku/single") { ex ->
            capturedToken.set(ex.requestHeaders.getFirst(AuthHeaders.HEADER_INTERNAL_TOKEN))
            ex.requestBody.readBytes()
            val bytes = """{"code":200,"message":"ok","data":{"id":1}}""".toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val invoker = RestSaveInvoker(
                objectMapper = objectMapper,
                baseUrl = "http://127.0.0.1:${server.address.port}",
                authProperties = authProperties,
            )
            val outcome = invoker.invoke(ImportBinding.Endpoint("POST", "/api/sku/single"), mapOf("skuCode" to "S-1"))
            assertThat(outcome).isInstanceOf(RestSaveInvoker.SaveOutcome.Ok::class.java)

            val token = capturedToken.get()
            assertThat(token).isNotBlank()
            val principal = WavesAuthTokenCodec.verify(token!!, authProperties.internalSecret)
            assertThat(principal?.type).isEqualTo(PrincipalType.INTERNAL_SERVICE)
            assertThat(principal?.serviceName).isEqualTo("waves-task")
        } finally {
            server.stop(0)
        }
    }
}
