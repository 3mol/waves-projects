package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.PublishChannelConfigPayload
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishPricePayload
import cc.miaooo.waves.common.event.PublishVariantPayload
import cc.miaooo.waves.ordersync.spi.PlatformProductPushException
import cc.miaooo.waves.ordersync.spi.PushProductCommand
import cc.miaooo.waves.ordersync.spi.UnpublishProductCommand
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException
import java.math.BigDecimal
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@Tag("order-sync")
class MedusaProductPusherTest {

    private fun anyMapArg(): Map<String, Any?> {
        ArgumentMatchers.any<Map<String, Any?>>()
        return emptyMap()
    }

    private fun eqStr(value: String): String = ArgumentMatchers.eq(value) ?: value

    private fun captureMap(captor: ArgumentCaptor<Map<String, Any?>>): Map<String, Any?> {
        captor.capture()
        return emptyMap()
    }

    private fun props(
        enabled: Boolean = true,
        productPushEnabled: Boolean = true,
        apiKey: String = "sk_test",
        shopCode: String = "MEDUSA",
        locationId: String = "",
        cacheSeconds: Long = 60L,
    ) = MedusaSyncProperties().apply {
        this.enabled = enabled
        this.productPushEnabled = productPushEnabled
        this.apiKey = apiKey
        this.shopCode = shopCode
        this.locationId = locationId
        this.metadataCacheSeconds = cacheSeconds
    }

    private fun sampleCommand(
        existingExternalProductId: String? = null,
        options: List<PublishOptionPayload> = listOf(PublishOptionPayload("Color", listOf("Black", "White"))),
        variants: List<PublishVariantPayload> = listOf(
            PublishVariantPayload(
                skuCode = "TEE-BLK-M",
                platformSku = "TEE-BLK-M",
                variantTitle = "Black / M",
                options = mapOf("Color" to "Black"),
                prices = listOf(
                    PublishPricePayload("usd", BigDecimal("29.50")),
                    PublishPricePayload("eur", BigDecimal("27.00")),
                ),
                allowBackorder = false,
                barcode = "123456",
            ),
        ),
    ) = PushProductCommand(
        publishRequestId = "PUB-1",
        listingId = 42L,
        spuCode = "SPU-TEE-1",
        shopCode = "MEDUSA",
        salesPlatform = SalesPlatform.INDEPENDENT,
        targetStatus = "published",
        existingExternalProductId = existingExternalProductId,
        title = "Classic Tee",
        subtitle = "Soft Cotton",
        handle = "waves-medusa-spu-tee-1",
        description = "Everyday tee",
        thumbnailUrl = "https://img.example/main.png",
        imageUrls = listOf("https://img.example/main.png", "https://img.example/alt.png"),
        options = options,
        channelConfig = PublishChannelConfigPayload(
            salesChannelIds = listOf("sc_1"),
            shippingProfileId = "sp_1",
            categoryIds = listOf("pcat_1"),
            discountable = true,
            weight = BigDecimal("250"),
            originCountry = "CN",
            material = "Cotton",
        ),
        variants = variants,
    )

    @Test
    fun `supports enforces platform and shopCode isolation and respects enabled flags`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaProductPusher(props(enabled = true, productPushEnabled = true, shopCode = "medusa"), client)

        assertThat(pusher.enabled).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "MEDUSA")).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "medusa")).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "WAVESSHOP")).isFalse()
        assertThat(pusher.supports(SalesPlatform.AMAZON, "MEDUSA")).isFalse()

        val disabled = MedusaProductPusher(props(enabled = true, productPushEnabled = false), client)
        assertThat(disabled.enabled).isFalse()
    }

    @Test
    fun `fetchPublishMetadata caches results for TTL and bypasses on forceRefresh`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        var now = Instant.parse("2026-12-26T10:00:00Z")
        val mutableClock = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant() = now
        }
        Mockito.`when`(client.listSalesChannelsRaw()).thenReturn(listOf("""{"id":"sc_1","name":"Default","is_disabled":false}"""))
        Mockito.`when`(client.listShippingProfilesRaw()).thenReturn(listOf("""{"id":"sp_1","name":"Standard","type":"default"}"""))
        Mockito.`when`(client.listRegionsRaw()).thenReturn(
            listOf("""{"id":"reg_eu","name":"EU","currency_code":"EUR","countries":[{"iso_2":"de"}]}"""),
            listOf("""{"id":"reg_us","name":"US","currency_code":"usd","countries":[{"iso_2":"us"}]}"""),
        )
        Mockito.`when`(client.listStockLocationsRaw()).thenReturn(listOf("""{"id":"sloc_1","name":"Main Warehouse"}"""))
        Mockito.`when`(client.listProductCategoriesRaw()).thenReturn(listOf("""{"id":"pcat_1","name":"Tees","handle":"tees","is_active":true}"""))

        val pusher = MedusaProductPusher(props(cacheSeconds = 60L), client, clock = mutableClock)
        val first = pusher.fetchPublishMetadata("MEDUSA")
        assertThat(first.reachable).isTrue()
        assertThat(first.salesChannels).hasSize(1)
        assertThat(first.shippingProfiles).hasSize(1)
        assertThat(first.supportedCurrencies).containsExactly("eur")
        assertThat(first.stockLocations.single().id).isEqualTo("sloc_1")
        assertThat(first.categories.single().handle).isEqualTo("tees")

        now = now.plusSeconds(30L)
        val cached = pusher.fetchPublishMetadata("MEDUSA", forceRefresh = false)
        assertThat(cached.supportedCurrencies).containsExactly("eur")
        Mockito.verify(client, Mockito.times(1)).listSalesChannelsRaw()

        val refreshed = pusher.fetchPublishMetadata("MEDUSA", forceRefresh = true)
        assertThat(refreshed.supportedCurrencies).containsExactly("usd")
        Mockito.verify(client, Mockito.times(2)).listSalesChannelsRaw()
    }

    @Test
    fun `fetchPublishMetadata returns unreachable metadata when disabled missing key or upstream fails`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        assertThat(MedusaProductPusher(props(enabled = false), client).fetchPublishMetadata("MEDUSA").reachable).isFalse()
        assertThat(MedusaProductPusher(props(apiKey = ""), client).fetchPublishMetadata("MEDUSA").reachable).isFalse()

        Mockito.`when`(client.listSalesChannelsRaw()).thenThrow(ResourceAccessException("timeout"))
        val unreachable = MedusaProductPusher(props(), client).fetchPublishMetadata("MEDUSA")
        assertThat(unreachable.reachable).isFalse()
        assertThat(unreachable.errorMessage).contains("超时")
    }

    @Test
    fun `pushProduct creates product with major unit prices and default option fallback`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        Mockito.`when`(client.findProductsByHandleRaw("waves-medusa-spu-tee-1")).thenReturn(emptyList())
        Mockito.`when`(client.createProduct(anyMapArg())).thenReturn("""{"product":{"id":"prod_new"}}""")
        Mockito.`when`(client.getProductRaw(eqStr("prod_new"), eqStr(RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)))
            .thenReturn(
                """
                {
                  "id": "prod_new",
                  "handle": "waves-medusa-spu-tee-1",
                  "status": "published",
                  "updated_at": "2026-12-26T10:05:00Z",
                  "variants": [
                    {
                      "id": "var_1",
                      "sku": "TEE-BLK-M",
                      "title": "Black / M",
                      "metadata": {"waves_sku_code": "TEE-BLK-M"},
                      "inventory_items": [
                        {"inventory_item_id": "iitem_1", "inventory": {"id": "iitem_1", "location_levels": [{"location_id": "sloc_1"}]}}
                      ]
                    }
                  ]
                }
                """.trimIndent(),
            )

        val pusher = MedusaProductPusher(props(), client)
        val cmd = sampleCommand(
            options = emptyList(),
            variants = listOf(
                PublishVariantPayload(
                    skuCode = "TEE-BLK-M",
                    platformSku = "TEE-BLK-M",
                    variantTitle = "Default",
                    options = emptyMap(),
                    prices = listOf(PublishPricePayload("USD", BigDecimal("29.50"))),
                ),
            ),
        )
        val receipt = pusher.pushProduct(cmd)

        @Suppress("UNCHECKED_CAST")
        val captor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, Any?>>
        Mockito.verify(client).createProduct(captureMap(captor))
        val payload = captor.value
        @Suppress("UNCHECKED_CAST")
        val opts = payload["options"] as List<Map<String, Any?>>
        assertThat(opts).hasSize(1)
        assertThat(opts.single()["title"]).isEqualTo("Default")
        @Suppress("UNCHECKED_CAST")
        val vars = payload["variants"] as List<Map<String, Any?>>
        assertThat(vars.single()["manage_inventory"]).isEqualTo(true)
        @Suppress("UNCHECKED_CAST")
        val prices = vars.single()["prices"] as List<Map<String, Any?>>
        assertThat(prices.single()["currency_code"]).isEqualTo("usd")
        assertThat(prices.single()["amount"]).isEqualTo(BigDecimal("29.50"))

        assertThat(receipt.externalProductId).isEqualTo("prod_new")
        assertThat(receipt.externalStatus).isEqualTo("published")
        assertThat(receipt.variantMappings).hasSize(1)
        assertThat(receipt.variantMappings.single().externalVariantId).isEqualTo("var_1")
        assertThat(receipt.variantMappings.single().inventoryMetaJson)
            .contains("iitem_1")
            .contains("sloc_1")
            .contains("\"has_location_level\":true")
        assertThat(receipt.stepLogs).hasSize(3)
        assertThat(receipt.stepLogs.all { it.status == "SUCCESS" }).isTrue()
    }

    @Test
    fun `pushProduct updates incrementally by handle without sending variants in main update`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val remoteJson = """
            {
              "id": "prod_exist",
              "handle": "waves-medusa-spu-tee-1",
              "status": "published",
              "options": [
                {"id": "opt_color", "title": "Color", "values": [{"value": "Black"}]}
              ],
              "variants": [
                {"id": "var_old", "sku": "TEE-BLK-M", "title": "Black / M"}
              ]
            }
        """.trimIndent()
        Mockito.`when`(client.findProductsByHandleRaw("waves-medusa-spu-tee-1")).thenReturn(listOf(remoteJson))
        Mockito.`when`(client.updateProduct(eqStr("prod_exist"), anyMapArg())).thenReturn("""{"product":{"id":"prod_exist"}}""")
        Mockito.`when`(client.updateProductOption(eqStr("prod_exist"), eqStr("opt_color"), anyMapArg())).thenReturn("{}")
        Mockito.`when`(client.createProductOption(eqStr("prod_exist"), anyMapArg())).thenReturn("{}")
        Mockito.`when`(client.batchProductVariants(eqStr("prod_exist"), anyMapArg())).thenReturn("{}")
        Mockito.`when`(client.getProductRaw(eqStr("prod_exist"), eqStr(RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)))
            .thenReturn(
                """
                {
                  "id": "prod_exist",
                  "handle": "waves-medusa-spu-tee-1",
                  "status": "published",
                  "variants": [
                    {"id": "var_old", "sku": "TEE-BLK-M", "inventory_items": [{"inventory_item_id": "ii_1", "inventory": {"location_levels": []}}]},
                    {"id": "var_new", "sku": "TEE-WHT-L", "inventory_items": [{"inventory_item_id": "ii_2", "inventory": {"location_levels": []}}]}
                  ]
                }
                """.trimIndent(),
            )
        Mockito.`when`(client.listStockLocationsRaw(limit = 5)).thenReturn(listOf("""{"id":"sloc_fallback"}"""))

        val cmd = sampleCommand(
            existingExternalProductId = null,
            options = listOf(
                PublishOptionPayload("Color", listOf("Black", "White")),
                PublishOptionPayload("Size", listOf("M", "L")),
            ),
            variants = listOf(
                PublishVariantPayload(
                    skuCode = "TEE-BLK-M",
                    platformSku = "TEE-BLK-M",
                    variantTitle = "Black / M",
                    options = mapOf("Color" to "Black", "Size" to "M"),
                    prices = listOf(PublishPricePayload("usd", BigDecimal("29.50"))),
                    existingExternalVariantId = "var_old",
                ),
                PublishVariantPayload(
                    skuCode = "TEE-WHT-L",
                    platformSku = "TEE-WHT-L",
                    variantTitle = "White / L",
                    options = mapOf("Color" to "White", "Size" to "L"),
                    prices = listOf(PublishPricePayload("usd", BigDecimal("31.00"))),
                ),
            ),
        )
        val pusher = MedusaProductPusher(props(), client)
        val receipt = pusher.pushProduct(cmd)

        Mockito.verify(client, Mockito.never()).createProduct(anyMapArg())

        @Suppress("UNCHECKED_CAST")
        val mainCaptor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, Any?>>
        Mockito.verify(client).updateProduct(eqStr("prod_exist"), captureMap(mainCaptor))
        assertThat(mainCaptor.value).doesNotContainKeys("variants", "options")

        Mockito.verify(client).updateProductOption(eqStr("prod_exist"), eqStr("opt_color"), anyMapArg())
        Mockito.verify(client).createProductOption(eqStr("prod_exist"), anyMapArg())

        @Suppress("UNCHECKED_CAST")
        val batchCaptor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, Any?>>
        Mockito.verify(client).batchProductVariants(eqStr("prod_exist"), captureMap(batchCaptor))
        val batchBody = batchCaptor.value
        assertThat(batchBody).doesNotContainKey("delete")
        @Suppress("UNCHECKED_CAST")
        val updated = batchBody["update"] as List<Map<String, Any?>>
        @Suppress("UNCHECKED_CAST")
        val created = batchBody["create"] as List<Map<String, Any?>>
        assertThat(updated.single()["id"]).isEqualTo("var_old")
        assertThat(created.single()["sku"]).isEqualTo("TEE-WHT-L")

        assertThat(receipt.variantMappings).hasSize(2)
        assertThat(receipt.variantMappings.first().inventoryMetaJson)
            .contains("sloc_fallback")
            .contains("\"has_location_level\":false")
    }

    @Test
    fun `pushProduct falls back to handle lookup when existingExternalProductId returns 404`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        Mockito.`when`(client.getProductRaw(eqStr("prod_gone"), eqStr(RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)))
            .thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", org.springframework.http.HttpHeaders(), ByteArray(0), StandardCharsets.UTF_8))
        Mockito.`when`(client.findProductsByHandleRaw("waves-medusa-spu-tee-1")).thenReturn(emptyList())
        Mockito.`when`(client.createProduct(anyMapArg())).thenReturn("""{"id":"prod_recreated"}""")
        Mockito.doReturn("""{"id":"prod_recreated","status":"published","variants":[]}""")
            .`when`(client).getProductRaw(eqStr("prod_recreated"), eqStr(RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS))

        val receipt = MedusaProductPusher(props(), client).pushProduct(sampleCommand(existingExternalProductId = "prod_gone"))
        assertThat(receipt.externalProductId).isEqualTo("prod_recreated")
    }

    @Test
    fun `pushProduct translates SKU conflict into non-retryable PlatformProductPushException`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        Mockito.`when`(client.findProductsByHandleRaw("waves-medusa-spu-tee-1")).thenReturn(emptyList())
        val body = """{"type":"invalid_data","message":"Variant with sku: TEE-BLK-M already exists."}"""
            .toByteArray(StandardCharsets.UTF_8)
        Mockito.`when`(client.createProduct(anyMapArg()))
            .thenThrow(HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", org.springframework.http.HttpHeaders(), body, StandardCharsets.UTF_8))

        assertThatThrownBy { MedusaProductPusher(props(), client).pushProduct(sampleCommand()) }
            .isInstanceOf(PlatformProductPushException::class.java)
            .satisfies({ ex ->
                val p = ex as PlatformProductPushException
                assertThat(p.errorCode).isEqualTo("SKU_CONFLICT")
                assertThat(p.errorSummary).contains("SKU").contains("已存在")
                assertThat(p.retryable).isFalse()
                assertThat(p.stepLogs.last().status).isEqualTo("FAILED")
                assertThat(p.stepLogs.last().httpStatus).isEqualTo(400)
            })
    }

    @Test
    fun `unpublishProduct sets status to draft and reports error when product missing`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        Mockito.`when`(client.getProductRaw(eqStr("prod_1"), eqStr(RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)))
            .thenReturn("""{"id":"prod_1","status":"published","variants":[]}""")
            .thenReturn("""{"id":"prod_1","status":"draft","variants":[]}""")
        Mockito.`when`(client.updateProduct(eqStr("prod_1"), anyMapArg())).thenReturn("""{"product":{"id":"prod_1","status":"draft"}}""")

        val receipt = MedusaProductPusher(props(), client).unpublishProduct(
            UnpublishProductCommand("UNPUB-1", 1L, "SPU-1", "MEDUSA", SalesPlatform.INDEPENDENT, "prod_1", "h-1"),
        )
        assertThat(receipt.externalStatus).isEqualTo("draft")

        Mockito.`when`(client.findProductsByHandleRaw("missing")).thenReturn(emptyList())
        assertThatThrownBy {
            MedusaProductPusher(props(), client).unpublishProduct(
                UnpublishProductCommand("UNPUB-2", 1L, "SPU-1", "MEDUSA", SalesPlatform.INDEPENDENT, null, "missing"),
            )
        }.isInstanceOf(PlatformProductPushException::class.java)
            .satisfies({ ex ->
                assertThat((ex as PlatformProductPushException).errorCode).isEqualTo("PRODUCT_NOT_FOUND")
            })
    }

    @Test
    fun `error translator covers all status categories and redacts basic credentials`() {
        fun clientErr(status: HttpStatus, body: String) =
            HttpClientErrorException.create(status, status.reasonPhrase, org.springframework.http.HttpHeaders(), body.toByteArray(StandardCharsets.UTF_8), StandardCharsets.UTF_8)

        assertThat(MedusaErrorTranslator.translate(clientErr(HttpStatus.UNAUTHORIZED, "")).errorCode).isEqualTo("AUTH_FAILED")
        assertThat(MedusaErrorTranslator.translate(clientErr(HttpStatus.FORBIDDEN, "")).errorCode).isEqualTo("AUTH_FAILED")
        assertThat(MedusaErrorTranslator.translate(clientErr(HttpStatus.NOT_FOUND, "")).errorCode).isEqualTo("RESOURCE_NOT_FOUND")
        assertThat(MedusaErrorTranslator.translate(clientErr(HttpStatus.TOO_MANY_REQUESTS, "")).retryable).isTrue()
        assertThat(MedusaErrorTranslator.translate(clientErr(HttpStatus.BAD_REQUEST, """{"message":"Product handle already exists"}""")).errorCode).isEqualTo("HANDLE_CONFLICT")
        assertThat(MedusaErrorTranslator.translate(clientErr(HttpStatus.BAD_REQUEST, """{"message":"shipping_profile_id invalid"}""")).errorCode).isEqualTo("CHANNEL_CONFIG_INVALID")
        assertThat(MedusaErrorTranslator.translate(clientErr(HttpStatus.BAD_REQUEST, """{"error":"bad payload"}""")).errorCode).isEqualTo("INVALID_REQUEST")

        val serverErr = MedusaErrorTranslator.translate(HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "Bad Gateway", org.springframework.http.HttpHeaders(), ByteArray(0), StandardCharsets.UTF_8))
        assertThat(serverErr.errorCode).isEqualTo("UPSTREAM_UNAVAILABLE")
        assertThat(serverErr.retryable).isTrue()

        val timeout = MedusaErrorTranslator.translate(ResourceAccessException("connect timed out"))
        assertThat(timeout.errorCode).isEqualTo("NETWORK_TIMEOUT")
        assertThat(timeout.retryable).isTrue()

        val unexpected = MedusaErrorTranslator.translate(IllegalStateException("boom"))
        assertThat(unexpected.errorCode).isEqualTo("UNEXPECTED_ERROR")
        assertThat(unexpected.retryable).isTrue()

        val masked = MedusaErrorTranslator.sanitizeRaw("Header Basic c2tfYWJjOg== " + "x".repeat(1200))
        assertThat(masked).doesNotContain("c2tfYWJjOg==").contains("Basic ***").endsWith("...")
        assertThat(MedusaErrorTranslator.sanitizeRaw("   ")).isNull()
    }

    @Test
    fun `pushProduct prunes obsolete options after updating variants and tolerates 400 on delete`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val remoteJson = """
            {
              "id": "prod_opts",
              "handle": "waves-medusa-spu-tee-1",
              "status": "published",
              "options": [
                {"id": "opt_cn_color", "title": "颜色", "values": [{"value": "黑"}]},
                {"id": "opt_cn_material", "title": "材质", "values": [{"value": "棉"}]}
              ],
              "variants": [
                {"id": "var_1", "sku": "TEE-BLK-M", "title": "黑 / 棉"}
              ]
            }
        """.trimIndent()
        Mockito.`when`(client.findProductsByHandleRaw("waves-medusa-spu-tee-1")).thenReturn(listOf(remoteJson))
        Mockito.`when`(client.updateProduct(eqStr("prod_opts"), anyMapArg())).thenReturn("""{"product":{"id":"prod_opts"}}""")
        Mockito.`when`(client.createProductOption(eqStr("prod_opts"), anyMapArg())).thenReturn("{}")
        Mockito.`when`(client.batchProductVariants(eqStr("prod_opts"), anyMapArg())).thenReturn("{}")
        Mockito.`when`(client.deleteProductOption(eqStr("prod_opts"), eqStr("opt_cn_color"))).thenReturn("{}")
        Mockito.`when`(client.deleteProductOption(eqStr("prod_opts"), eqStr("opt_cn_material"))).thenReturn("{}")
        Mockito.`when`(client.getProductRaw(eqStr("prod_opts"), eqStr(RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)))
            .thenReturn("""{"id":"prod_opts","status":"published","variants":[{"id":"var_1","sku":"TEE-BLK-M"}]}""")

        val cmd = sampleCommand(
            existingExternalProductId = null,
            options = listOf(PublishOptionPayload("Color", listOf("Black"))),
            variants = listOf(
                PublishVariantPayload(
                    skuCode = "TEE-BLK-M",
                    platformSku = "TEE-BLK-M",
                    variantTitle = "Obsidian",
                    options = mapOf("Color" to "Obsidian"),
                    prices = listOf(PublishPricePayload("usd", BigDecimal("29.50"))),
                    existingExternalVariantId = "var_1",
                ),
            ),
        )

        val receipt = MedusaProductPusher(props(), client).pushProduct(cmd)
        val inOrder = Mockito.inOrder(client)
        @Suppress("UNCHECKED_CAST")
        val optCaptor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, Any?>>
        inOrder.verify(client).createProductOption(eqStr("prod_opts"), captureMap(optCaptor))
        assertThat(optCaptor.value["title"]).isEqualTo("Color")
        @Suppress("UNCHECKED_CAST")
        assertThat(optCaptor.value["values"] as List<String>).containsExactly("Black", "Obsidian")
        inOrder.verify(client).batchProductVariants(eqStr("prod_opts"), anyMapArg())
        inOrder.verify(client).deleteProductOption("prod_opts", "opt_cn_color")
        inOrder.verify(client).deleteProductOption("prod_opts", "opt_cn_material")
        assertThat(receipt.stepLogs.first { it.step == "prune_options" }.status).isEqualTo("SUCCESS")

        // When deleting an obsolete option returns 400 (still referenced), publish still succeeds
        Mockito.reset(client)
        Mockito.`when`(client.findProductsByHandleRaw("waves-medusa-spu-tee-1")).thenReturn(listOf(remoteJson))
        Mockito.`when`(client.updateProduct(eqStr("prod_opts"), anyMapArg())).thenReturn("""{"product":{"id":"prod_opts"}}""")
        Mockito.`when`(client.createProductOption(eqStr("prod_opts"), anyMapArg())).thenReturn("{}")
        Mockito.`when`(client.batchProductVariants(eqStr("prod_opts"), anyMapArg())).thenReturn("{}")
        Mockito.`when`(client.deleteProductOption(eqStr("prod_opts"), eqStr("opt_cn_color")))
            .thenThrow(HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", org.springframework.http.HttpHeaders(), """{"message":"Option still in use"}""".toByteArray(StandardCharsets.UTF_8), StandardCharsets.UTF_8))
        Mockito.`when`(client.deleteProductOption(eqStr("prod_opts"), eqStr("opt_cn_material"))).thenReturn("{}")
        Mockito.`when`(client.getProductRaw(eqStr("prod_opts"), eqStr(RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)))
            .thenReturn("""{"id":"prod_opts","status":"published","variants":[{"id":"var_1","sku":"TEE-BLK-M"}]}""")

        val tolerantReceipt = MedusaProductPusher(props(), client).pushProduct(cmd)
        assertThat(tolerantReceipt.externalProductId).isEqualTo("prod_opts")
        val pruneLog = tolerantReceipt.stepLogs.first { it.step == "prune_options" }
        assertThat(pruneLog.status).isEqualTo("SKIPPED")
        assertThat(pruneLog.detail).contains("颜色")
    }

    @Test
    fun `fetchPublishMetadata invalidates cache when dynamic credentials change`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        var currentKey = "sk_first_key"
        val secretProvider = object : cc.miaooo.waves.ordersync.spi.ShopSecretConfigProvider {
            override fun listAll(): List<cc.miaooo.waves.common.secret.ShopSecretSnapshot> = listOf(
                cc.miaooo.waves.common.secret.ShopSecretSnapshot(
                    shopCode = "MEDUSA-DYN",
                    shopName = "Medusa Dyn",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = cc.miaooo.waves.common.secret.ShopSecretConfig(
                        authorized = true,
                        secret = cc.miaooo.waves.common.secret.MedusaPlatformSecret(currentKey, "http://dyn:9000"),
                    ),
                ),
            )
        }
        val disabledProps = props(enabled = false, apiKey = "", cacheSeconds = 300L)
        val pusher = MedusaProductPusher(
            props = disabledProps,
            client = client,
            clock = Clock.fixed(Instant.parse("2026-12-26T08:00:00Z"), ZoneOffset.UTC),
            configResolver = MedusaShopConfigResolver(disabledProps, secretProvider),
        )
        val seenKeys = mutableListOf<String?>()
        Mockito.`when`(client.listSalesChannelsRaw()).thenAnswer {
            seenKeys.add(MedusaConnectionContext.get()?.apiKey)
            listOf("""{"id":"sc_1","name":"Default"}""")
        }
        Mockito.`when`(client.listShippingProfilesRaw()).thenReturn(emptyList())
        Mockito.`when`(client.listRegionsRaw()).thenReturn(emptyList())
        Mockito.`when`(client.listStockLocationsRaw()).thenReturn(emptyList())
        Mockito.`when`(client.listProductCategoriesRaw()).thenReturn(emptyList())

        val first = pusher.fetchPublishMetadata("MEDUSA-DYN")
        assertThat(first.reachable).isTrue()
        // Same key hits cache
        pusher.fetchPublishMetadata("MEDUSA-DYN")
        assertThat(seenKeys).containsExactly("sk_first_key")

        // Credential rotation invalidates cache immediately
        currentKey = "sk_rotated_key"
        val rotated = pusher.fetchPublishMetadata("MEDUSA-DYN")
        assertThat(rotated.reachable).isTrue()
        assertThat(seenKeys).containsExactly("sk_first_key", "sk_rotated_key")
    }
}
