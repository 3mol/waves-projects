package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformRetryableException
import cc.miaooo.waves.ordersync.spi.PushInventoryCommand
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException

@Tag("order-sync")
class MedusaInventoryPusherTest {

    private fun props(
        enabled: Boolean = true,
        pushEnabled: Boolean = true,
        apiKey: String = "sk_test",
        shopCode: String = "MEDUSA",
        locationId: String = "",
        mode: MedusaInventoryMode = MedusaInventoryMode.DIRECT_STOCKED,
    ): MedusaSyncProperties = MedusaSyncProperties().apply {
        this.enabled = enabled
        this.inventoryPushEnabled = pushEnabled
        this.apiKey = apiKey
        this.shopCode = shopCode
        this.locationId = locationId
        this.inventoryMode = mode
    }

    private fun cmd(
        sku: String = "SKU-1",
        shopCode: String = "MEDUSA",
        qty: Int = 20,
        version: Long = 3L,
        metaJson: String? = null,
    ) = PushInventoryCommand(
        reportRequestId = "req-$version",
        shopCode = shopCode,
        platformSku = sku,
        skuCode = "INT-$sku",
        salesPlatform = SalesPlatform.INDEPENDENT,
        sellableQty = qty,
        reportVersion = version,
        forceReport = false,
        externalInventoryMetaJson = metaJson,
    )

    @Test
    fun `supports isolates by platform and shopCode and respects enabled flags`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(shopCode = "MEDUSA"), client)

        assertThat(pusher.platform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(pusher.adapterName).isEqualTo("MedusaInventoryPusher")
        assertThat(pusher.enabled).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "medusa")).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "WAVESSHOP")).isFalse()
        assertThat(pusher.supports(SalesPlatform.AMAZON, "MEDUSA")).isFalse()

        val disabled = MedusaInventoryPusher(props(enabled = true, pushEnabled = false), client)
        assertThat(disabled.enabled).isFalse()
    }

    @Test
    fun `hot path DIRECT_STOCKED updates location level with zero GET calls`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(), client)
        Mockito.`when`(client.updateInventoryLocationLevel("iitem_1", "sloc_1", 25)).thenReturn("{}")

        val receipt = pusher.pushInventory(
            cmd(
                qty = 25,
                version = 5L,
                metaJson = """{"inventory_item_id":"iitem_1","location_id":"sloc_1","has_location_level":true}""",
            ),
        )

        assertThat(receipt.adapterName).isEqualTo("MedusaInventoryPusher")
        assertThat(receipt.externalRequestId).isEqualTo("MEDUSA-INV-iitem_1-sloc_1-v5")
        assertThat(receipt.refreshedInventoryMetaJson).isNull()
        Mockito.verify(client).updateInventoryLocationLevel("iitem_1", "sloc_1", 25)
        Mockito.verifyNoMoreInteractions(client)
    }

    @Test
    fun `hot path creates location level when has_location_level is false and returns refreshed meta`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(), client)
        Mockito.`when`(client.createInventoryLocationLevel("iitem_1", "sloc_1", 12)).thenReturn("{}")

        val receipt = pusher.pushInventory(
            cmd(
                qty = 12,
                version = 2L,
                metaJson = """{"inventory_item_id":"iitem_1","location_id":"sloc_1","has_location_level":false}""",
            ),
        )

        assertThat(receipt.refreshedInventoryMetaJson)
            .contains("\"inventory_item_id\":\"iitem_1\"")
            .contains("\"location_id\":\"sloc_1\"")
            .contains("\"has_location_level\":true")
        Mockito.verify(client).createInventoryLocationLevel("iitem_1", "sloc_1", 12)
        Mockito.verifyNoMoreInteractions(client)
    }

    @Test
    fun `hot path clamps negative sellableQty to zero`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(), client)
        Mockito.`when`(client.updateInventoryLocationLevel("iitem_1", "sloc_1", 0)).thenReturn("{}")

        pusher.pushInventory(
            cmd(
                qty = -5,
                metaJson = """{"inventory_item_id":"iitem_1","location_id":"sloc_1","has_location_level":true}""",
            ),
        )
        Mockito.verify(client).updateInventoryLocationLevel("iitem_1", "sloc_1", 0)
    }

    @Test
    fun `cold path triggers on missing meta and falls back to stock locations API`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(), client)

        Mockito.`when`(client.listInventoryItemsBySkuRaw("SKU-NEW"))
            .thenReturn(listOf("""{"id":"iitem_new","sku":"SKU-NEW","location_levels":[]}"""))
        Mockito.`when`(client.listStockLocationsRaw())
            .thenReturn(listOf("""{"id":"sloc_default"}"""))
        Mockito.`when`(client.createInventoryLocationLevel("iitem_new", "sloc_default", 9)).thenReturn("{}")

        val receipt = pusher.pushInventory(cmd(sku = "SKU-NEW", qty = 9, version = 1L, metaJson = null))

        assertThat(receipt.externalRequestId).isEqualTo("MEDUSA-INV-iitem_new-sloc_default-v1")
        assertThat(receipt.refreshedInventoryMetaJson)
            .contains("iitem_new")
            .contains("sloc_default")
            .contains("\"has_location_level\":true")
        Mockito.verify(client).listInventoryItemsBySkuRaw("SKU-NEW")
        Mockito.verify(client).listStockLocationsRaw()
        Mockito.verify(client).createInventoryLocationLevel("iitem_new", "sloc_default", 9)
    }

    @Test
    fun `hot path 404 self-heals via cold path and returns refreshed meta`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(), client)

        Mockito.`when`(client.updateInventoryLocationLevel("iitem_old", "sloc_old", 30))
            .thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", org.springframework.http.HttpHeaders.EMPTY, ByteArray(0), null))
        Mockito.`when`(client.listInventoryItemsBySkuRaw("SKU-1"))
            .thenReturn(listOf("""{"id":"iitem_new","sku":"SKU-1","location_levels":[{"location_id":"sloc_new","reserved_quantity":4}]}"""))
        Mockito.`when`(client.updateInventoryLocationLevel("iitem_new", "sloc_new", 30)).thenReturn("{}")

        val receipt = pusher.pushInventory(
            cmd(
                sku = "SKU-1",
                qty = 30,
                version = 7L,
                metaJson = """{"inventory_item_id":"iitem_old","location_id":"sloc_old","has_location_level":true}""",
            ),
        )

        assertThat(receipt.externalRequestId).isEqualTo("MEDUSA-INV-iitem_new-sloc_new-v7")
        assertThat(receipt.refreshedInventoryMetaJson).contains("iitem_new").contains("sloc_new")
        Mockito.verify(client).updateInventoryLocationLevel("iitem_new", "sloc_new", 30)
    }

    @Test
    fun `ALIGN_AVAILABLE queries reserved_quantity and adds it to stocked_quantity`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(mode = MedusaInventoryMode.ALIGN_AVAILABLE), client)

        Mockito.`when`(client.listInventoryItemsBySkuRaw("SKU-1"))
            .thenReturn(listOf("""{"id":"iitem_1","sku":"SKU-1","location_levels":[{"location_id":"sloc_1","reserved_quantity":6}]}"""))
        Mockito.`when`(client.updateInventoryLocationLevel("iitem_1", "sloc_1", 26)).thenReturn("{}")

        val receipt = pusher.pushInventory(
            cmd(
                sku = "SKU-1",
                qty = 20,
                version = 4L,
                metaJson = """{"inventory_item_id":"iitem_1","location_id":"sloc_1","has_location_level":true}""",
            ),
        )

        assertThat(receipt.message).contains("stocked_quantity=26").contains("reserved=6")
        Mockito.verify(client).updateInventoryLocationLevel("iitem_1", "sloc_1", 26)
    }

    @Test
    fun `throws PlatformPermanentException for blank apiKey missing sku and missing location`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)

        val noKey = MedusaInventoryPusher(props(apiKey = " "), client)
        assertThatThrownBy { noKey.pushInventory(cmd()) }
            .isInstanceOf(PlatformPermanentException::class.java)
            .hasMessageContaining("apiKey")

        val pusher = MedusaInventoryPusher(props(), client)
        Mockito.`when`(client.listInventoryItemsBySkuRaw("MISSING")).thenReturn(emptyList())
        assertThatThrownBy { pusher.pushInventory(cmd(sku = "MISSING")) }
            .isInstanceOf(PlatformPermanentException::class.java)
            .hasMessageContaining("MISSING")

        Mockito.`when`(client.listInventoryItemsBySkuRaw("NO-LOC"))
            .thenReturn(listOf("""{"id":"iitem_1","sku":"NO-LOC","location_levels":[]}"""))
        Mockito.`when`(client.listStockLocationsRaw()).thenReturn(emptyList())
        assertThatThrownBy { pusher.pushInventory(cmd(sku = "NO-LOC")) }
            .isInstanceOf(PlatformPermanentException::class.java)
            .hasMessageContaining("Stock Location")
    }

    @Test
    fun `maps 429 503 and network errors to retryable and 400 to permanent`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaInventoryPusher(props(), client)
        val meta = """{"inventory_item_id":"iitem_1","location_id":"sloc_1","has_location_level":true}"""

        Mockito.`when`(client.updateInventoryLocationLevel("iitem_1", "sloc_1", 1))
            .thenThrow(HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests", org.springframework.http.HttpHeaders.EMPTY, ByteArray(0), null))
        assertThatThrownBy { pusher.pushInventory(cmd(qty = 1, metaJson = meta)) }
            .isInstanceOf(PlatformRetryableException::class.java)

        Mockito.`when`(client.updateInventoryLocationLevel("iitem_1", "sloc_1", 2))
            .thenThrow(HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "Unavailable", org.springframework.http.HttpHeaders.EMPTY, ByteArray(0), null))
        assertThatThrownBy { pusher.pushInventory(cmd(qty = 2, metaJson = meta)) }
            .isInstanceOf(PlatformRetryableException::class.java)

        Mockito.`when`(client.updateInventoryLocationLevel("iitem_1", "sloc_1", 3))
            .thenThrow(ResourceAccessException("connect timeout"))
        assertThatThrownBy { pusher.pushInventory(cmd(qty = 3, metaJson = meta)) }
            .isInstanceOf(PlatformRetryableException::class.java)

        Mockito.`when`(client.updateInventoryLocationLevel("iitem_1", "sloc_1", 4))
            .thenThrow(HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", org.springframework.http.HttpHeaders.EMPTY, ByteArray(0), null))
        assertThatThrownBy { pusher.pushInventory(cmd(qty = 4, metaJson = meta)) }
            .isInstanceOf(PlatformPermanentException::class.java)
    }

    @Test
    fun `pushInventory resolves dynamic shop credentials and applies connection context`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val disabledProps = props(enabled = false, apiKey = "", shopCode = "MEDUSA")
        val secretProvider = object : cc.miaooo.waves.ordersync.spi.ShopSecretConfigProvider {
            override fun listAll(): List<cc.miaooo.waves.common.secret.ShopSecretSnapshot> = listOf(
                cc.miaooo.waves.common.secret.ShopSecretSnapshot(
                    shopCode = "MEDUSA-SHOP2",
                    shopName = "Medusa 2",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = cc.miaooo.waves.common.secret.ShopSecretConfig(
                        authorized = true,
                        secret = cc.miaooo.waves.common.secret.MedusaPlatformSecret("sk_inv_shop2", "http://shop2:9000"),
                    ),
                ),
            )
        }
        val pusher = MedusaInventoryPusher(disabledProps, client, MedusaShopConfigResolver(disabledProps, secretProvider))
        Mockito.`when`(client.updateInventoryLocationLevel("iitem_2", "sloc_2", 9)).thenAnswer {
            assertThat(MedusaConnectionContext.get()?.apiKey).isEqualTo("sk_inv_shop2")
            assertThat(MedusaConnectionContext.get()?.baseUrl).isEqualTo("http://shop2:9000")
            "{}"
        }

        assertThat(pusher.isEnabledFor(SalesPlatform.INDEPENDENT, "MEDUSA-SHOP2")).isTrue()
        assertThat(pusher.isEnabledFor(SalesPlatform.INDEPENDENT, "MEDUSA")).isFalse()

        val receipt = pusher.pushInventory(
            cmd(
                shopCode = "MEDUSA-SHOP2",
                qty = 9,
                version = 7L,
                metaJson = """{"inventory_item_id":"iitem_2","location_id":"sloc_2","has_location_level":true}""",
            ),
        )
        assertThat(receipt.externalRequestId).isEqualTo("MEDUSA-INV-iitem_2-sloc_2-v7")
        assertThat(MedusaConnectionContext.get()).isNull()
    }
}
