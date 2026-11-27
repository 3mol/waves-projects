package cc.miaooo.waves.goods

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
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

@SpringBootTest(
    properties = [
        "spring.autoconfigure.exclude=" +
            "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
            "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration," +
            "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration",
        "waves.auth.enforce=true",
        "waves.auth.require-annotation-by-default=true",
        "waves.auth.permission-report.enabled=false",
    ],
)
@AutoConfigureMockMvc
class GoodsSecurityWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var authProperties: WavesAuthProperties

    @Test
    fun `enforces 401 unauthenticated, VIEWER read 200 write 403, OPERATOR write 200`() {
        mockMvc.perform(get("/api/goods"))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.code").value(401))

        val viewerHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-VIEWER",
                username = "viewer",
                roles = setOf("VIEWER"),
                permissions = setOf("goods:item:read", "goods:category:read"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(get("/api/goods").header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))

        mockMvc.perform(
            post("/api/category")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code":"CAT-DENY","name":"拒绝"}"""),
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.code").value(403))

        val opHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-OP",
                username = "operator",
                roles = setOf("OPERATOR"),
                permissions = setOf("goods:category:write"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(
            post("/api/category")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, opHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code":"CAT-ALLOW","name":"允许"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
    }
}
