package cc.miaooo.waves.auth

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import com.fasterxml.jackson.databind.ObjectMapper
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest
@AutoConfigureMockMvc
class AuthWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var authProperties: WavesAuthProperties

    @Test
    fun `login sets HttpOnly WAVES_SESSION cookie and returns token and user info`() {
        val res = mockMvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"username":"admin","password":"Admin@123456"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("${AuthHeaders.COOKIE_SESSION}=")))
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.token").isNotEmpty)
            .andExpect(jsonPath("$.data.user.username").value("admin"))
            .andExpect(jsonPath("$.data.user.roles[0]").value("ADMIN"))
            .andReturn()

        val token = objectMapper.readTree(res.response.contentAsString).path("data").path("token").asText()

        // Introspect requires internal service token
        mockMvc.perform(
            post("/api/auth/internal/introspect")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"token":"$token"}"""),
        ).andExpect(status().isUnauthorized)

        val internalHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-gateway"),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/auth/internal/introspect")
                .header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"token":"$token"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.valid").value(true))
            .andExpect(jsonPath("$.data.username").value("admin"))
    }

    @Test
    fun `me requires authenticated header and rejects missing header with 401`() {
        mockMvc.perform(get("/api/auth/me"))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.code").value(401))

        val adminHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-ADMIN",
                username = "admin",
                roles = setOf("ADMIN"),
                permissions = setOf("*"),
                sessionId = "sid-test",
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(get("/api/auth/me").header(AuthHeaders.HEADER_AUTH_CONTEXT, adminHeader))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.username").value("admin"))
    }

    @Test
    fun `iam endpoints return 403 for operator and 200 for admin`() {
        val opHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-OPERATOR",
                username = "operator",
                roles = setOf("OPERATOR"),
                permissions = setOf("goods:sku:read"),
                sessionId = "sid-op",
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(get("/api/iam/users").header(AuthHeaders.HEADER_AUTH_CONTEXT, opHeader))
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.code").value(403))

        val adminHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-ADMIN",
                username = "admin",
                roles = setOf("ADMIN"),
                permissions = setOf("*"),
                sessionId = "sid-admin",
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(get("/api/iam/users").header(AuthHeaders.HEADER_AUTH_CONTEXT, adminHeader))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.total").value(3))
    }

    @Test
    fun `internal permission sync endpoint enforces internal token and updates permission tree`() {
        val syncBody = """
            {
              "serviceName": "waves-inventory",
              "permissions": [
                {"code":"inventory:stock:read","displayName":"查看库存","domain":"inventory","group":"库存"},
                {"code":"inventory:stock:adjust","displayName":"调整库存","domain":"inventory","group":"库存"}
              ]
            }
        """.trimIndent()

        mockMvc.perform(
            post("/api/iam/internal/permissions/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .content(syncBody),
        ).andExpect(status().isUnauthorized)

        val adminHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-ADMIN",
                username = "admin",
                roles = setOf("ADMIN"),
                permissions = setOf("*"),
                sessionId = "sid-admin",
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/iam/internal/permissions/sync")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, adminHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(syncBody),
        ).andExpect(status().isForbidden)

        val internalHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-inventory"),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/iam/internal/permissions/sync")
                .header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content(syncBody),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.inserted").value(2))

        mockMvc.perform(get("/api/iam/permissions").header(AuthHeaders.HEADER_AUTH_CONTEXT, adminHeader))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data[?(@.domain=='inventory')].groups[0].permissions[0].code").isNotEmpty)
    }
}
