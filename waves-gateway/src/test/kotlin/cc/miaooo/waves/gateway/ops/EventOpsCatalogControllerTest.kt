package cc.miaooo.waves.gateway.ops

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import cc.miaooo.waves.gateway.security.GatewayAuthProperties
import cc.miaooo.waves.gateway.security.SessionResolver
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpCookie
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import reactor.core.publisher.Mono

class EventOpsCatalogControllerTest {

    private val secret = "gateway-catalog-ctrl-secret-0123456789"
    private val sampleCatalog = EventOpsCatalog(
        dltServices = listOf(EventOpsServiceEntry("waves-trade", "交易服务", listOf("PlatformOrderReceived"))),
        outboxServices = listOf(EventOpsServiceEntry("waves-base", "基础数据服务", listOf("ShopSecretConfigChanged"))),
    )

    private val adminUser = AuthPrincipal(
        type = PrincipalType.USER,
        userCode = "U-ADMIN",
        username = "admin",
        roles = setOf(AuthHeaders.ROLE_ADMIN),
        permissions = setOf(AuthHeaders.WILDCARD_PERMISSION),
    )

    private val operatorUser = AuthPrincipal(
        type = PrincipalType.USER,
        userCode = "U-OP",
        username = "operator",
        roles = setOf("OPERATOR"),
        permissions = setOf("goods:sku:read"),
    )

    private fun newController(authEnabled: Boolean = true): EventOpsCatalogController {
        val props = GatewayAuthProperties().apply {
            enabled = authEnabled
            internalSecret = secret
        }
        val resolver = object : SessionResolver {
            override fun resolve(rawToken: String): Mono<AuthPrincipal> = when (rawToken) {
                "admin-token" -> Mono.just(adminUser)
                "operator-token" -> Mono.just(operatorUser)
                else -> Mono.empty()
            }
        }
        val catalogService = mock(EventOpsCatalogService::class.java)
        `when`(catalogService.fetchCatalog()).thenReturn(Mono.just(sampleCatalog))
        return EventOpsCatalogController(props, resolver, catalogService)
    }

    @Test
    fun `enforces auth and ADMIN role across bearer, cookie, internal token, and disabled auth`() {
        val ctrl = newController()

        // 1. unauthenticated -> 401
        val unauth = ctrl.catalog(MockServerWebExchange.from(MockServerHttpRequest.get("/api/ops/events/catalog").build())).block()!!
        assertThat(unauth.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)

        // 2. invalid bearer -> 401
        val badBearer = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token")
                    .build(),
            ),
        ).block()!!
        assertThat(badBearer.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)

        // 3. blank bearer with valid cookie -> 401 (no fallback to cookie)
        val blankBearer = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer ")
                    .cookie(HttpCookie(AuthHeaders.COOKIE_SESSION, "admin-token"))
                    .build(),
            ),
        ).block()!!
        assertThat(blankBearer.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)

        // 4. non-ADMIN -> 403
        val forbidden = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer operator-token")
                    .build(),
            ),
        ).block()!!
        assertThat(forbidden.statusCode).isEqualTo(HttpStatus.FORBIDDEN)

        // 5. ADMIN bearer -> 200
        val adminBearer = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                    .build(),
            ),
        ).block()!!
        assertThat(adminBearer.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(adminBearer.body?.data).isEqualTo(sampleCatalog)

        // 6. ADMIN cookie -> 200
        val adminCookie = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .cookie(HttpCookie(AuthHeaders.COOKIE_SESSION, "admin-token"))
                    .build(),
            ),
        ).block()!!
        assertThat(adminCookie.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(adminCookie.body?.data).isEqualTo(sampleCatalog)

        // 7. valid INTERNAL_SERVICE token -> 200
        val internalToken = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-task"),
            secret,
        )
        val internalOk = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalToken)
                    .build(),
            ),
        ).block()!!
        assertThat(internalOk.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(internalOk.body?.data).isEqualTo(sampleCatalog)

        // 8. forged internal token -> 401
        val forgedInternal = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .header(AuthHeaders.HEADER_INTERNAL_TOKEN, "forged.token")
                    .build(),
            ),
        ).block()!!
        assertThat(forgedInternal.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)

        // 9. USER-typed token passed as internal token -> 401
        val userAsInternal = WavesAuthTokenCodec.sign(adminUser, secret)
        val wrongType = ctrl.catalog(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/ops/events/catalog")
                    .header(AuthHeaders.HEADER_INTERNAL_TOKEN, userAsInternal)
                    .build(),
            ),
        ).block()!!
        assertThat(wrongType.statusCode).isEqualTo(HttpStatus.UNAUTHORIZED)

        // 10. auth disabled -> 200
        val disabledCtrl = newController(authEnabled = false)
        val disabledOk = disabledCtrl.catalog(
            MockServerWebExchange.from(MockServerHttpRequest.get("/api/ops/events/catalog").build()),
        ).block()!!
        assertThat(disabledOk.statusCode).isEqualTo(HttpStatus.OK)
        assertThat(disabledOk.body?.data).isEqualTo(sampleCatalog)
    }
}
