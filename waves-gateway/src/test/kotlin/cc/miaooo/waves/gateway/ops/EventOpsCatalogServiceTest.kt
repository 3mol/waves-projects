package cc.miaooo.waves.gateway.ops

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import cc.miaooo.waves.gateway.security.GatewayAuthProperties
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition
import org.springframework.cloud.gateway.route.RouteDefinition
import org.springframework.cloud.gateway.route.RouteDefinitionLocator
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.net.URI
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

class EventOpsCatalogServiceTest {

    private val mapper = jacksonObjectMapper()
    private val secret = "gateway-catalog-test-secret-0123456789"
    private val authProps = GatewayAuthProperties().apply {
        internalSecret = secret
        contextTtlSeconds = 60L
    }
    private val opsProps = GatewayOpsProperties().apply {
        probeTimeoutMs = 300L
    }

    private fun route(id: String, uri: String, pathPattern: String): RouteDefinition =
        RouteDefinition().apply {
            this.id = id
            this.uri = URI.create(uri)
            this.predicates = listOf(PredicateDefinition("Path=$pathPattern"))
        }

    private fun jsonResponse(body: String, status: HttpStatus = HttpStatus.OK): ClientResponse =
        ClientResponse.create(status)
            .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
            .body(body)
            .build()

    @Test
    fun `discovers ops routes in order, ignores unrelated and reserved paths, and deduplicates`() {
        val locator = RouteDefinitionLocator {
            Flux.fromIterable(
                listOf(
                    route("goods-service", "http://waves-trade:8080", "/api/goods/**"),
                    route("ops-events-reserved", "http://ignored:8080", "/api/ops/events/**"),
                    route("ops-base", "http://waves-base:8080", "/api/ops/waves-base/**"),
                    route("ops-trade", "http://waves-trade:8080", "/api/ops/waves-trade/**"),
                    route("ops-trade-dup", "http://waves-trade-2:8080", "/api/ops/waves-trade/**"),
                    route("ops-stats", "http://waves-stats:8080/", "/api/ops/waves-stats/**"),
                ),
            )
        }
        val service = EventOpsCatalogService(locator, WebClient.builder(), authProps, opsProps, mapper)

        val targets = service.discoverTargets().block()!!
        assertThat(targets.map { it.code }).containsExactly("waves-base", "waves-trade", "waves-stats")
        assertThat(targets.map { it.baseUri }).containsExactly(
            "http://waves-base:8080",
            "http://waves-trade:8080",
            "http://waves-stats:8080",
        )
    }

    @Test
    fun `probes downstream services with internal token, splits capabilities, and skips unhealthy services`() {
        val locator = RouteDefinitionLocator {
            Flux.fromIterable(
                listOf(
                    route("ops-base", "http://waves-base:8080", "/api/ops/waves-base/**"),
                    route("ops-trade", "http://waves-trade:8080", "/api/ops/waves-trade/**"),
                    route("ops-stats", "http://waves-stats:8080", "/api/ops/waves-stats/**"),
                    route("ops-neither", "http://waves-neither:8080", "/api/ops/waves-neither/**"),
                    route("ops-404", "http://waves-404:8080", "/api/ops/waves-404/**"),
                    route("ops-500", "http://waves-500:8080", "/api/ops/waves-500/**"),
                    route("ops-bad-json", "http://waves-bad:8080", "/api/ops/waves-bad/**"),
                    route("ops-slow", "http://waves-slow:8080", "/api/ops/waves-slow/**"),
                ),
            )
        }

        val capturedTokens = CopyOnWriteArrayList<String?>()
        val exchangeFn = ExchangeFunction { req: ClientRequest ->
            capturedTokens.add(req.headers().getFirst(AuthHeaders.HEADER_INTERNAL_TOKEN))
            when (req.url().toString()) {
                "http://waves-base:8080/api/ops/waves-base/metadata" -> Mono.just(
                    jsonResponse(
                        """{"code":200,"message":"success","data":{"code":"waves-base","label":"基础数据服务","outboxEnabled":true,"outboxTopics":["ShopSecretConfigChanged","ShopSecretConfigChanged"," "],"dltEnabled":false,"dltTopics":[]}}""",
                    ),
                )
                "http://waves-trade:8080/api/ops/waves-trade/metadata" -> Mono.just(
                    jsonResponse(
                        """{"code":200,"message":"success","data":{"code":"waves-trade-renamed","label":" ","outboxEnabled":true,"outboxTopics":["GoodsListingChanged"],"dltEnabled":true,"dltTopics":["PlatformOrderReceived"]}}""",
                    ),
                )
                "http://waves-stats:8080/api/ops/waves-stats/metadata" -> Mono.just(
                    jsonResponse(
                        """{"code":200,"message":"success","data":{"code":"waves-stats","label":"经营统计服务","outboxEnabled":false,"outboxTopics":[],"dltEnabled":true,"dltTopics":["ShipmentCompleted"]}}""",
                    ),
                )
                "http://waves-neither:8080/api/ops/waves-neither/metadata" -> Mono.just(
                    jsonResponse(
                        """{"code":200,"message":"success","data":{"code":"waves-neither","label":"无能力","outboxEnabled":false,"outboxTopics":[],"dltEnabled":false,"dltTopics":[]}}""",
                    ),
                )
                "http://waves-404:8080/api/ops/waves-404/metadata" -> Mono.just(
                    jsonResponse("""{"code":404,"message":"not found"}""", HttpStatus.NOT_FOUND),
                )
                "http://waves-500:8080/api/ops/waves-500/metadata" -> Mono.just(
                    jsonResponse("""{"code":500,"message":"boom"}""", HttpStatus.INTERNAL_SERVER_ERROR),
                )
                "http://waves-bad:8080/api/ops/waves-bad/metadata" -> Mono.just(
                    jsonResponse("{not-json"),
                )
                "http://waves-slow:8080/api/ops/waves-slow/metadata" -> Mono.delay(Duration.ofSeconds(2))
                    .thenReturn(jsonResponse("""{"code":200,"message":"success","data":{"code":"waves-slow","label":"慢服务","outboxEnabled":true,"outboxTopics":[],"dltEnabled":true,"dltTopics":[]}}"""))
                else -> Mono.error(IllegalStateException("Unexpected URL: ${req.url()}"))
            }
        }

        val service = EventOpsCatalogService(
            routeDefinitionLocator = locator,
            webClientBuilder = WebClient.builder().exchangeFunction(exchangeFn),
            authProperties = authProps,
            opsProperties = opsProps,
            objectMapper = mapper,
        )

        val catalog = service.fetchCatalog().block()!!

        assertThat(capturedTokens).hasSize(8)
        capturedTokens.forEach { token ->
            assertThat(token).isNotBlank()
            val principal = WavesAuthTokenCodec.verify(token!!, secret)
            assertThat(principal?.type).isEqualTo(PrincipalType.INTERNAL_SERVICE)
            assertThat(principal?.serviceName).isEqualTo("waves-gateway")
        }

        assertThat(catalog.outboxServices).containsExactly(
            EventOpsServiceEntry("waves-base", "基础数据服务", listOf("ShopSecretConfigChanged")),
            EventOpsServiceEntry("waves-trade", "waves-trade", listOf("GoodsListingChanged")),
        )
        assertThat(catalog.dltServices).containsExactly(
            EventOpsServiceEntry("waves-trade", "waves-trade", listOf("PlatformOrderReceived")),
            EventOpsServiceEntry("waves-stats", "经营统计服务", listOf("ShipmentCompleted")),
        )
    }
}
