package cc.miaooo.waves.goods.sourcing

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
        "waves.sourcing.poll-enabled=false",
    ],
)
@AutoConfigureMockMvc
class SourcingWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var authProperties: WavesAuthProperties

    @Test
    fun `enforces RBAC on sourcing endpoints and executes mock workflow end to end`() {
        mockMvc.perform(get("/api/goods/sourcing/providers"))
            .andExpect(status().isUnauthorized)

        val viewerHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-VIEWER",
                username = "viewer",
                roles = setOf("VIEWER"),
                permissions = setOf("goods:sourcing:read"),
            ),
            authProperties.internalSecret,
        )
        mockMvc.perform(get("/api/goods/sourcing/providers").header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
        mockMvc.perform(
            post("/api/goods/sourcing/jobs")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, viewerHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"offerUrls":["1057376718563"],"provider":"MOCK_1688"}"""),
        )
            .andExpect(status().isForbidden)

        val opHeader = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-OP",
                username = "operator",
                roles = setOf("OPERATOR"),
                permissions = setOf("goods:sourcing:read", "goods:sourcing:write"),
            ),
            authProperties.internalSecret,
        )

        mockMvc.perform(
            post("/api/goods/sourcing/jobs")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, opHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"offerUrls":["https://detail.1688.com/offer/888999111222.html"],"provider":"MOCK_1688","includeDetailImages":true}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
            .andExpect(jsonPath("$.data.succeededCount").value(1))

        mockMvc.perform(
            get("/api/goods/sourcing/drafts")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, opHeader),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].draftCode").value("DRF-1688-888999111222"))
            .andExpect(
                jsonPath("$.data.content[0].mediaCollectionName")
                    .value(org.hamcrest.Matchers.startsWith("1688-888999111222-")),
            )

        // Import requires ALL three permissions (sourcing:write + spu:write + sku:write)
        mockMvc.perform(
            post("/api/goods/sourcing/drafts/DRF-1688-888999111222/import")
                .header(AuthHeaders.HEADER_AUTH_CONTEXT, opHeader),
        )
            .andExpect(status().isForbidden)
    }
}
