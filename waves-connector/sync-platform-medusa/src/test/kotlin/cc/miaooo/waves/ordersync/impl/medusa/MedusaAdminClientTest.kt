package cc.miaooo.waves.ordersync.impl.medusa

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.math.BigDecimal
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64

@Tag("order-sync")
class MedusaAdminClientTest {

    private fun props(apiKey: String = "sk_test_123"): MedusaSyncProperties = MedusaSyncProperties().apply {
        this.enabled = true
        this.baseUrl = "http://localhost:9000"
        this.apiKey = apiKey
        this.connectTimeoutMs = 1000L
        this.readTimeoutMs = 2000L
    }

    private fun expectedBasicHeader(apiKey: String): String =
        "Basic " + Base64.getEncoder().encodeToString("$apiKey:".toByteArray(StandardCharsets.UTF_8))

    @Test
    fun `listOrders sends Basic auth and query params with created_at gte`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_abc"))
        val since = Instant.parse("2026-12-26T03:00:00Z")

        val body = """
            {
              "orders": [
                {
                  "id": "order_1",
                  "display_id": 1,
                  "status": "pending",
                  "payment_status": "captured",
                  "currency_code": "eur",
                  "created_at": "2026-12-26T03:16:23.626Z",
                  "items": [
                    {"id": "item_1", "variant_sku": "SWEATSHIRT-S", "quantity": 2, "unit_price": 10.5}
                  ]
                }
              ],
              "count": 1,
              "offset": 0,
              "limit": 50
            }
        """.trimIndent()

        server.expect(requestTo(containsString("/admin/orders?")))
            .andExpect(requestTo(containsString("order=created_at")))
            .andExpect(requestTo(containsString("limit=50")))
            .andExpect(requestTo(containsString("offset=0")))
            .andExpect(requestTo(containsString("created_at%5Bgte%5D=2026-12-26T03:00:00Z")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_abc")))
            .andRespond(withSuccess(body, MediaType.APPLICATION_JSON))

        val resp = client.listOrders(since, limit = 50, offset = 0)
        server.verify()

        assertThat(resp.count).isEqualTo(1)
        assertThat(resp.orders).hasSize(1)
        val order = resp.orders.first()
        assertThat(order.id).isEqualTo("order_1")
        assertThat(order.displayId).isEqualTo(1L)
        assertThat(order.paymentStatus).isEqualTo("captured")
        assertThat(order.currencyCode).isEqualTo("eur")
        assertThat(order.items).hasSize(1)
        assertThat(order.items.first().variantSku).isEqualTo("SWEATSHIRT-S")
        assertThat(order.items.first().quantity).isEqualTo(2)
        assertThat(order.items.first().unitPrice).isEqualByComparingTo(BigDecimal("10.5"))
    }

    @Test
    fun `listOrders omits created_at filter when null and handles empty body`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_abc"))

        server.expect(requestTo(containsString("/admin/orders?")))
            .andExpect(requestTo(org.hamcrest.Matchers.not(containsString("created_at%5Bgte%5D"))))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("", MediaType.APPLICATION_JSON))

        val resp = client.listOrders(createdAtGte = null, limit = 20, offset = 10)
        server.verify()

        assertThat(resp.orders).isEmpty()
    }

    @Test
    fun `listOrders propagates HTTP error response`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_bad"))

        server.expect(requestTo(containsString("/admin/orders?")))
            .andRespond(withStatus(HttpStatus.UNAUTHORIZED))

        assertThatThrownBy { client.listOrders(null, 10, 0) }
            .isInstanceOf(RestClientResponseException::class.java)
        server.verify()
    }

    @Test
    fun `secondary constructor builds client from properties`() {
        val client = RestClientMedusaAdminClient(props("sk_ctor"))
        assertThat(client).isNotNull
    }

    @Test
    fun `listOrdersRaw listProductsRaw and listProductsBySkusRaw preserve raw json and exact sku match`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_raw"))

        val ordersBody = """{"orders":[{"id":"order_r1","display_id":7,"status":"pending","extra_field":"keep_me"}]}"""
        val productsBody = """{"products":[{"id":"prod_1","title":"Tee","variants":[{"id":"v1","sku":"TEE-S"}]},{"id":"prod_2","title":"Other","variants":[{"id":"v2","sku":"TEE-XL"}]}]}"""

        server.expect(requestTo(containsString("/admin/orders?")))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(ordersBody, MediaType.APPLICATION_JSON))
        server.expect(requestTo(containsString("/admin/products?")))
            .andExpect(requestTo(containsString("updated_at%5Bgte%5D=2026-12-26T02:00:00Z")))
            .andRespond(withSuccess(productsBody, MediaType.APPLICATION_JSON))
        server.expect(requestTo(containsString("/admin/products?")))
            .andExpect(requestTo(containsString("q=TEE-S")))
            .andRespond(withSuccess(productsBody, MediaType.APPLICATION_JSON))

        val rawOrders = client.listOrdersRaw(null, 10, 0)
        assertThat(rawOrders).hasSize(1)
        assertThat(rawOrders.single()).contains("extra_field").contains("keep_me")

        val rawProducts = client.listProductsRaw(Instant.parse("2026-12-26T02:00:00Z"), 10, 0)
        assertThat(rawProducts).hasSize(2)

        val matched = client.listProductsBySkusRaw(setOf("TEE-S"))
        assertThat(matched).hasSize(1)
        assertThat(matched.single()).contains("prod_1")
        assertThat(client.listProductsBySkusRaw(emptySet())).isEmpty()

        server.verify()
    }

    @Test
    fun `inventory admin endpoints send GET and POST requests cleanly`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_inv"))

        server.expect(requestTo(containsString("/admin/stock-locations?")))
            .andExpect(requestTo(containsString("limit=20")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_inv")))
            .andRespond(withSuccess("""{"stock_locations":[{"id":"sloc_1","name":"Main"}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo(containsString("/admin/inventory-items?")))
            .andExpect(requestTo(containsString("sku=SKU-1")))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"inventory_items":[{"id":"iitem_1","sku":"SKU-1","location_levels":[]}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/inventory-items/iitem_1/location-levels/sloc_1"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_inv")))
            .andRespond(withSuccess("""{"inventory_item":{"id":"iitem_1"}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/inventory-items/iitem_1/location-levels"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_inv")))
            .andRespond(withSuccess("""{"inventory_item":{"id":"iitem_1"}}""", MediaType.APPLICATION_JSON))

        val locations = client.listStockLocationsRaw(limit = 20)
        val items = client.listInventoryItemsBySkuRaw(" SKU-1 ")
        val updated = client.updateInventoryLocationLevel("iitem_1", "sloc_1", 15)
        val created = client.createInventoryLocationLevel("iitem_1", "sloc_2", 8)
        server.verify()

        assertThat(locations).hasSize(1)
        assertThat(locations.single()).contains("sloc_1")
        assertThat(items).hasSize(1)
        assertThat(items.single()).contains("iitem_1")
        assertThat(updated).contains("iitem_1")
        assertThat(created).contains("iitem_1")
    }

    @Test
    fun `order detail fulfillment shipment and cancel endpoints send expected requests`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_wb"))

        server.expect(requestTo(containsString("/admin/orders/ord_1?fields=")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_wb")))
            .andRespond(withSuccess("""{"order":{"id":"ord_1","status":"pending"}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/orders/ord_1/fulfillments"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"order":{"fulfillments":[{"id":"ful_1"}]}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/orders/ord_1/fulfillments/ful_1/shipments"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"order":{"fulfillments":[{"id":"ful_1"}]}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/orders/ord_1/cancel"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"order":{"id":"ord_1","status":"canceled"}}""", MediaType.APPLICATION_JSON))

        assertThat(client.getOrderRaw("ord_1", "id,status")).contains("ord_1")
        assertThat(client.createOrderFulfillment("ord_1", mapOf("items" to emptyList<Any>()))).contains("ful_1")
        assertThat(client.createOrderShipment("ord_1", "ful_1", mapOf("items" to emptyList<Any>()))).contains("ful_1")
        assertThat(client.cancelOrder("ord_1")).contains("canceled")
        server.verify()
    }

    @Test
    fun `product publish metadata and mutation endpoints send expected requests`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_pub"))

        server.expect(requestTo(containsString("/admin/sales-channels?limit=50")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_pub")))
            .andRespond(withSuccess("""{"sales_channels":[{"id":"sc_1","name":"Default","is_disabled":false}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo(containsString("/admin/shipping-profiles?limit=50")))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"shipping_profiles":[{"id":"sp_1","name":"Default Profile","type":"default"}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo(containsString("/admin/regions?limit=50")))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"regions":[{"id":"reg_1","name":"EU","currency_code":"eur"}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo(containsString("/admin/product-categories?limit=100")))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"product_categories":[{"id":"pcat_1","name":"Tees","handle":"tees"}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo(containsString("/admin/products/prod_1?fields=")))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"product":{"id":"prod_1","title":"Tee"}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo(containsString("/admin/products?handle=my-tee")))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""{"products":[{"id":"prod_1","handle":"my-tee"}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/products"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"product":{"id":"prod_new"}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/products/prod_1"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"product":{"id":"prod_1","status":"draft"}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/products/prod_1/options"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"product":{"id":"prod_1"}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/products/prod_1/options/opt_1"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"product":{"id":"prod_1"}}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/products/prod_1/options/opt_old"))
            .andExpect(method(HttpMethod.DELETE))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_pub")))
            .andRespond(withSuccess("""{"id":"opt_old","deleted":true}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo("http://localhost:9000/admin/products/prod_1/variants/batch"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""{"created":[],"updated":[]}""", MediaType.APPLICATION_JSON))

        assertThat(client.listSalesChannelsRaw()).hasSize(1)
        assertThat(client.listShippingProfilesRaw()).hasSize(1)
        assertThat(client.listRegionsRaw()).hasSize(1)
        assertThat(client.listProductCategoriesRaw()).hasSize(1)
        assertThat(client.getProductRaw("prod_1")).contains("\"id\":\"prod_1\"").doesNotContain("\"product\"")
        assertThat(client.findProductsByHandleRaw("my-tee")).hasSize(1)
        assertThat(client.createProduct(mapOf("title" to "Tee"))).contains("prod_new")
        assertThat(client.updateProduct("prod_1", mapOf("status" to "draft"))).contains("draft")
        assertThat(client.createProductOption("prod_1", mapOf("title" to "Color"))).contains("prod_1")
        assertThat(client.updateProductOption("prod_1", "opt_1", mapOf("values" to listOf("Black")))).contains("prod_1")
        assertThat(client.deleteProductOption("prod_1", "opt_old")).contains("opt_old")
        assertThat(client.batchProductVariants("prod_1", mapOf("create" to emptyList<Any>()))).contains("created")
        server.verify()
    }

    @Test
    fun `MedusaConnectionContext overrides Basic auth key and baseUrl per thread and restores afterwards`() {
        val builder = RestClient.builder().baseUrl("http://localhost:9000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val client = RestClientMedusaAdminClient(builder.build(), props("sk_default"))

        server.expect(requestTo(containsString("/admin/stock-locations")))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_override")))
            .andRespond(withSuccess("""{"stock_locations":[{"id":"sloc_override"}]}""", MediaType.APPLICATION_JSON))

        server.expect(requestTo(containsString("/admin/stock-locations")))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedBasicHeader("sk_default")))
            .andRespond(withSuccess("""{"stock_locations":[{"id":"sloc_default"}]}""", MediaType.APPLICATION_JSON))

        val overrideResult = MedusaConnectionContext.withConnection("http://localhost:9000", "sk_override") {
            client.listStockLocationsRaw()
        }
        assertThat(overrideResult.single()).contains("sloc_override")
        assertThat(MedusaConnectionContext.get()).isNull()

        val defaultResult = client.listStockLocationsRaw()
        assertThat(defaultResult.single()).contains("sloc_default")
        server.verify()

        val httpServer = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        try {
            var seenAuth: String? = null
            httpServer.createContext("/admin/stock-locations") { exchange ->
                seenAuth = exchange.requestHeaders.getFirst(HttpHeaders.AUTHORIZATION)
                val bytes = """{"stock_locations":[{"id":"sloc_remote"}]}""".toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            httpServer.start()
            val dynamicBaseUrl = "http://127.0.0.1:${httpServer.address.port}"
            val remoteResult = MedusaConnectionContext.withConnection(dynamicBaseUrl, "sk_remote_shop") {
                client.listStockLocationsRaw()
            }
            assertThat(remoteResult.single()).contains("sloc_remote")
            assertThat(seenAuth).isEqualTo(expectedBasicHeader("sk_remote_shop"))
        } finally {
            httpServer.stop(0)
        }
    }
}
