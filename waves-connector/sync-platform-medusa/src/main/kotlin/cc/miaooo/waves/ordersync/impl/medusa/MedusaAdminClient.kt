package cc.miaooo.waves.ordersync.impl.medusa

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

interface MedusaAdminClient {
    fun listOrders(createdAtGte: Instant?, limit: Int, offset: Int): MedusaOrderListResponse
    fun listOrdersRaw(createdAtGte: Instant?, limit: Int, offset: Int): List<String>
    fun listProductsRaw(updatedAtGte: Instant?, limit: Int, offset: Int): List<String>
    fun listProductsBySkusRaw(skus: Set<String>): List<String>
    fun listStockLocationsRaw(limit: Int = 50): List<String>
    fun listInventoryItemsBySkuRaw(sku: String): List<String>
    fun updateInventoryLocationLevel(inventoryItemId: String, locationId: String, stockedQuantity: Int): String
    fun createInventoryLocationLevel(inventoryItemId: String, locationId: String, stockedQuantity: Int): String
    fun getOrderRaw(orderId: String, fields: String): String
    fun createOrderFulfillment(orderId: String, body: Map<String, Any?>): String
    fun createOrderShipment(orderId: String, fulfillmentId: String, body: Map<String, Any?>): String
    fun cancelOrder(orderId: String): String
    fun listSalesChannelsRaw(limit: Int = 50): List<String>
    fun listShippingProfilesRaw(limit: Int = 50): List<String>
    fun listRegionsRaw(limit: Int = 50): List<String>
    fun listProductCategoriesRaw(limit: Int = 100): List<String>
    fun getProductRaw(productId: String, fields: String = RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS): String
    fun findProductsByHandleRaw(handle: String): List<String>
    fun createProduct(body: Map<String, Any?>): String
    fun updateProduct(productId: String, body: Map<String, Any?>): String
    fun createProductOption(productId: String, body: Map<String, Any?>): String
    fun updateProductOption(productId: String, optionId: String, body: Map<String, Any?>): String
    fun deleteProductOption(productId: String, optionId: String): String
    fun batchProductVariants(productId: String, body: Map<String, Any?>): String
}

/**
 * Medusa Admin REST API 客户端。
 * 始终注册为 Bean（构造函数无网络 I/O），兼容 GraalVM Native Image AOT 运行期配置开关。
 */
@Component
class RestClientMedusaAdminClient(
    private val restClient: RestClient,
    private val props: MedusaSyncProperties,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
) : MedusaAdminClient {

    @Autowired
    constructor(props: MedusaSyncProperties) : this(buildRestClient(props), props, jacksonObjectMapper())

    private val defaultBaseUrl: String
        get() = props.baseUrl.trimEnd('/')

    private val restClientByBaseUrl = ConcurrentHashMap<String, RestClient>()

    override fun listOrders(createdAtGte: Instant?, limit: Int, offset: Int): MedusaOrderListResponse =
        activeRestClient().get()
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
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(MedusaOrderListResponse::class.java)
            ?: MedusaOrderListResponse()

    override fun listOrdersRaw(createdAtGte: Instant?, limit: Int, offset: Int): List<String> {
        val rawBody = activeRestClient().get()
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
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "orders")
    }

    override fun listProductsRaw(updatedAtGte: Instant?, limit: Int, offset: Int): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/products")
                    .queryParam("fields", PRODUCT_FIELDS)
                    .queryParam("order", "updated_at")
                    .queryParam("limit", limit)
                    .queryParam("offset", offset)
                if (updatedAtGte != null) {
                    uriBuilder.queryParam("updated_at[gte]", updatedAtGte.toString())
                }
                uriBuilder.build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "products")
    }

    override fun listProductsBySkusRaw(skus: Set<String>): List<String> {
        val normalized = skus.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (normalized.isEmpty()) return emptyList()
        val dedupById = LinkedHashMap<String, String>()
        for (sku in normalized) {
            val rawBody = activeRestClient().get()
                .uri { uriBuilder ->
                    uriBuilder
                        .path("/admin/products")
                        .queryParam("fields", PRODUCT_FIELDS)
                        .queryParam("q", sku)
                        .queryParam("limit", 20)
                        .build()
                }
                .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                .retrieve()
                .body(String::class.java)
                .orEmpty()
            for (productJson in extractArrayNodes(rawBody, "products")) {
                val node = objectMapper.readTree(productJson)
                val productId = node.path("id").asText("").trim()
                if (productId.isEmpty()) continue
                val variants = node.path("variants")
                val hasExactSku = variants.isArray && variants.any { v ->
                    v.path("sku").asText("").trim() in normalized
                }
                if (hasExactSku) {
                    dedupById.putIfAbsent(productId, productJson)
                }
            }
        }
        return dedupById.values.toList()
    }

    override fun listStockLocationsRaw(limit: Int): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/stock-locations")
                    .queryParam("limit", limit)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "stock_locations")
    }

    override fun listInventoryItemsBySkuRaw(sku: String): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/inventory-items")
                    .queryParam("sku", sku.trim())
                    .queryParam("fields", INVENTORY_ITEM_FIELDS)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "inventory_items")
    }

    override fun updateInventoryLocationLevel(
        inventoryItemId: String,
        locationId: String,
        stockedQuantity: Int,
    ): String = activeRestClient().post()
        .uri("/admin/inventory-items/{inventoryItemId}/location-levels/{locationId}", inventoryItemId, locationId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(mapOf("stocked_quantity" to stockedQuantity))
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun createInventoryLocationLevel(
        inventoryItemId: String,
        locationId: String,
        stockedQuantity: Int,
    ): String = activeRestClient().post()
        .uri("/admin/inventory-items/{inventoryItemId}/location-levels", inventoryItemId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(mapOf("location_id" to locationId, "stocked_quantity" to stockedQuantity))
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun getOrderRaw(orderId: String, fields: String): String = activeRestClient().get()
        .uri { uriBuilder ->
            uriBuilder
                .path("/admin/orders/{orderId}")
                .queryParam("fields", fields)
                .build(orderId)
        }
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun createOrderFulfillment(orderId: String, body: Map<String, Any?>): String = activeRestClient().post()
        .uri("/admin/orders/{orderId}/fulfillments", orderId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun createOrderShipment(
        orderId: String,
        fulfillmentId: String,
        body: Map<String, Any?>,
    ): String = activeRestClient().post()
        .uri("/admin/orders/{orderId}/fulfillments/{fulfillmentId}/shipments", orderId, fulfillmentId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun cancelOrder(orderId: String): String = activeRestClient().post()
        .uri("/admin/orders/{orderId}/cancel", orderId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun listSalesChannelsRaw(limit: Int): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/sales-channels")
                    .queryParam("limit", limit)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "sales_channels")
    }

    override fun listShippingProfilesRaw(limit: Int): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/shipping-profiles")
                    .queryParam("limit", limit)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "shipping_profiles")
    }

    override fun listRegionsRaw(limit: Int): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/regions")
                    .queryParam("limit", limit)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "regions")
    }

    override fun listProductCategoriesRaw(limit: Int): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/product-categories")
                    .queryParam("limit", limit)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "product_categories")
    }

    override fun getProductRaw(productId: String, fields: String): String {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/products/{productId}")
                    .queryParam("fields", fields)
                    .build(productId)
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        if (rawBody.isBlank()) return ""
        val root = objectMapper.readTree(rawBody)
        val productNode = root.path("product")
        return if (productNode.isObject) {
            objectMapper.writeValueAsString(productNode)
        } else {
            rawBody
        }
    }

    override fun findProductsByHandleRaw(handle: String): List<String> {
        val rawBody = activeRestClient().get()
            .uri { uriBuilder ->
                uriBuilder
                    .path("/admin/products")
                    .queryParam("handle", handle.trim())
                    .queryParam("fields", PUBLISH_PRODUCT_FIELDS)
                    .queryParam("limit", 10)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
            .retrieve()
            .body(String::class.java)
            .orEmpty()
        return extractArrayNodes(rawBody, "products")
    }

    override fun createProduct(body: Map<String, Any?>): String = activeRestClient().post()
        .uri("/admin/products")
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun updateProduct(productId: String, body: Map<String, Any?>): String = activeRestClient().post()
        .uri("/admin/products/{productId}", productId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun createProductOption(productId: String, body: Map<String, Any?>): String = activeRestClient().post()
        .uri("/admin/products/{productId}/options", productId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun updateProductOption(
        productId: String,
        optionId: String,
        body: Map<String, Any?>,
    ): String = activeRestClient().post()
        .uri("/admin/products/{productId}/options/{optionId}", productId, optionId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun deleteProductOption(productId: String, optionId: String): String = activeRestClient().delete()
        .uri("/admin/products/{productId}/options/{optionId}", productId, optionId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    override fun batchProductVariants(productId: String, body: Map<String, Any?>): String = activeRestClient().post()
        .uri("/admin/products/{productId}/variants/batch", productId)
        .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .body(String::class.java)
        .orEmpty()

    private fun extractArrayNodes(rawBody: String, field: String): List<String> {
        if (rawBody.isBlank()) return emptyList()
        val root = objectMapper.readTree(rawBody)
        val arr = root.path(field)
        if (!arr.isArray) return emptyList()
        return arr.map { objectMapper.writeValueAsString(it) }
    }

    private fun activeRestClient(): RestClient {
        val overrideBaseUrl = MedusaConnectionContext.get()?.baseUrl?.trimEnd('/')
        if (overrideBaseUrl.isNullOrEmpty() || overrideBaseUrl == defaultBaseUrl) {
            return restClient
        }
        return restClientByBaseUrl.computeIfAbsent(overrideBaseUrl) { baseUrl ->
            buildRestClient(baseUrl, props)
        }
    }

    private fun basicAuthHeader(): String {
        val effectiveApiKey = MedusaConnectionContext.get()?.apiKey?.takeIf { it.isNotBlank() } ?: props.apiKey
        val authValue = Base64.getEncoder()
            .encodeToString("${effectiveApiKey.trim()}:".toByteArray(StandardCharsets.UTF_8))
        return "Basic $authValue"
    }

    companion object {
        const val ORDER_FIELDS = "id,display_id,status,payment_status,currency_code,created_at,updated_at,*items"
        const val PRODUCT_FIELDS =
            "id,title,status,updated_at,*variants,*variants.prices,*variants.inventory_items,*variants.inventory_items.inventory,*variants.inventory_items.inventory.location_levels"
        const val PUBLISH_PRODUCT_FIELDS =
            "id,title,handle,status,updated_at,*options,*options.values,*variants,*variants.options,*variants.prices,*variants.inventory_items,*variants.inventory_items.inventory,*variants.inventory_items.inventory.location_levels"
        const val INVENTORY_ITEM_FIELDS = "id,sku,*location_levels"

        private fun buildRestClient(props: MedusaSyncProperties): RestClient =
            buildRestClient(props.baseUrl.trimEnd('/'), props)

        private fun buildRestClient(baseUrl: String, props: MedusaSyncProperties): RestClient {
            val requestFactory = SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofMillis(props.connectTimeoutMs.coerceAtLeast(100L)))
                setReadTimeout(Duration.ofMillis(props.readTimeoutMs.coerceAtLeast(100L)))
            }
            return RestClient.builder()
                .baseUrl(baseUrl.trimEnd('/'))
                .requestFactory(requestFactory)
                .build()
        }
    }
}
