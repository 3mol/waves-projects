package cc.miaooo.waves.ordersync.impl.medusa

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpHeaders
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.Base64

interface MedusaAdminClient {
    fun listOrders(createdAtGte: Instant?, limit: Int, offset: Int): MedusaOrderListResponse
}

@Component
@ConditionalOnProperty(name = ["waves.sync.medusa.enabled"], havingValue = "true")
class RestClientMedusaAdminClient(
    private val restClient: RestClient,
    private val props: MedusaSyncProperties,
) : MedusaAdminClient {

    @Autowired
    constructor(props: MedusaSyncProperties) : this(buildRestClient(props), props)

    override fun listOrders(createdAtGte: Instant?, limit: Int, offset: Int): MedusaOrderListResponse {
        val authValue = Base64.getEncoder()
            .encodeToString("${props.apiKey.trim()}:".toByteArray(StandardCharsets.UTF_8))

        return restClient.get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/orders")
                    .queryParam("fields", ORDER_FIELDS)
                    .queryParam("order", "created_at")
                    .queryParam("limit", limit)
                    .queryParam("offset", offset)
                if (createdAtGte != null) {
                    uriBuilder.queryParam("created_at[gte]", createdAtGte.toString())
                }
                uriBuilder.build()
            }
            .header(HttpHeaders.AUTHORIZATION, "Basic $authValue")
            .retrieve()
            .body(MedusaOrderListResponse::class.java)
            ?: MedusaOrderListResponse()
    }

    companion object {
        const val ORDER_FIELDS = "id,display_id,status,payment_status,currency_code,created_at,*items"

        private fun buildRestClient(props: MedusaSyncProperties): RestClient {
            val requestFactory = SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofMillis(props.connectTimeoutMs.coerceAtLeast(100L)))
                setReadTimeout(Duration.ofMillis(props.readTimeoutMs.coerceAtLeast(100L)))
            }
            return RestClient.builder()
                .baseUrl(props.baseUrl.trimEnd('/'))
                .requestFactory(requestFactory)
                .build()
        }
    }
}
