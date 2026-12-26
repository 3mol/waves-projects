package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.SyncCursor
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.Instant

@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class MedusaProductPullerTest {

    @Mock private lateinit var client: MedusaAdminClient

    private lateinit var props: MedusaSyncProperties
    private lateinit var puller: MedusaProductPuller

    @BeforeEach
    fun setUp() {
        props = MedusaSyncProperties().apply {
            enabled = true
            productSyncEnabled = true
            apiKey = "sk_test"
            shopCode = "MEDUSA"
            pageSize = 2
            maxPagesPerTick = 2
            lookbackSeconds = 5L
        }
        puller = MedusaProductPuller(props, client)
    }

    private fun productJson(
        id: String,
        sku: String,
        updatedAt: String = "2026-12-26T03:00:00Z",
        status: String = "published",
        inventoryItemId: String = "iitem_1",
        locationId: String = "sloc_1",
        includeLevel: Boolean = true,
    ): String {
        val levelJson = if (includeLevel) {
            """[{"location_id":"$locationId","stocked_quantity":10}]"""
        } else {
            "[]"
        }
        return """
            {
              "id": "$id",
              "title": "Sweatshirt",
              "status": "$status",
              "updated_at": "$updatedAt",
              "variants": [
                {
                  "id": "var_$sku",
                  "title": "S",
                  "sku": "$sku",
                  "prices": [{"currency_code": "usd", "amount": 29.5}],
                  "inventory_items": [
                    {
                      "inventory_item_id": "$inventoryItemId",
                      "inventory": {
                        "id": "$inventoryItemId",
                        "location_levels": $levelJson
                      }
                    }
                  ]
                },
                {
                  "id": "var_empty",
                  "title": "NoSku",
                  "sku": ""
                }
              ]
            }
        """.trimIndent()
    }

    @Test
    fun `supports matches only INDEPENDENT and configured shopCode`() {
        assertThat(puller.supports(SalesPlatform.INDEPENDENT, "medusa")).isTrue()
        assertThat(puller.supports(SalesPlatform.INDEPENDENT, "WAVESSHOP")).isFalse()
        assertThat(puller.supports(SalesPlatform.AMAZON, "MEDUSA")).isFalse()

        props.productSyncEnabled = false
        assertThat(puller.enabled).isFalse()
        props.productSyncEnabled = true
        assertThat(puller.enabled).isTrue()
    }

    @Test
    fun `pullProducts paginates deduplicates advances cursor and skips when apiKey blank`() {
        props.apiKey = "  "
        assertThat(puller.pullProducts(null, 2).documents).isEmpty()
        assertThat(puller.pullProductsBySkus(setOf("SKU-1"))).isEmpty()
        verifyNoInteractions(client)

        props.apiKey = "sk_test"
        `when`(client.listProductsRaw(null, 2, 0)).thenReturn(
            listOf(
                productJson("prod_1", "SKU-1", "2026-12-26T03:00:00Z"),
                productJson("prod_2", "SKU-2", "2026-12-26T03:01:00Z"),
            ),
        )
        `when`(client.listProductsRaw(null, 2, 2)).thenReturn(
            listOf(
                productJson("prod_2", "SKU-2", "2026-12-26T03:01:00Z"),
                productJson("prod_3", "SKU-3", "2026-12-26T03:02:00Z"),
            ),
        )

        val batch = puller.pullProducts(null, 2)
        assertThat(batch.documents.map { it.externalProductId }).containsExactly("prod_1", "prod_2", "prod_3")
        assertThat(batch.documents.first().skuHints).containsExactly("SKU-1")
        assertThat(batch.nextCursor?.timestamp).isEqualTo(Instant.parse("2026-12-26T03:02:00Z"))
        assertThat(batch.nextCursor?.lastId).isEqualTo("prod_3")
        assertThat(batch.hasMore).isTrue()
    }

    @Test
    fun `pullProducts swallows client errors and pullProductsBySkus applies lookback and delegates`() {
        val cursor = SyncCursor(timestamp = Instant.parse("2026-12-26T03:05:00Z"), lastId = "prod_5")
        val since = Instant.parse("2026-12-26T03:04:55Z")
        `when`(client.listProductsRaw(since, 2, 0)).thenThrow(RuntimeException("502"))
        assertThat(puller.pullProducts(cursor, 2).documents).isEmpty()
        verify(client).listProductsRaw(since, 2, 0)

        `when`(client.listProductsBySkusRaw(setOf("SKU-9"))).thenReturn(
            listOf(productJson("prod_9", "SKU-9")),
        )
        val onDemand = puller.pullProductsBySkus(setOf("SKU-9"))
        assertThat(onDemand.map { it.externalProductId }).containsExactly("prod_9")
    }

    @Test
    fun `mapDocument extracts variants price and inventory metadata jsonb`() {
        val json = productJson("prod_1", "SWEATSHIRT-S", inventoryItemId = "iitem_99", locationId = "sloc_hk")
        val products = puller.mapDocument("medusa", json)

        assertThat(products).hasSize(1)
        val p = products.single()
        assertThat(p.shopCode).isEqualTo("MEDUSA")
        assertThat(p.platformSku).isEqualTo("SWEATSHIRT-S")
        assertThat(p.externalProductId).isEqualTo("prod_1")
        assertThat(p.externalVariantId).isEqualTo("var_SWEATSHIRT-S")
        assertThat(p.currencyCode).isEqualTo("USD")
        assertThat(p.listPrice).isEqualByComparingTo(BigDecimal("29.50"))
        assertThat(p.externalInventoryMetaJson).contains("iitem_99").contains("sloc_hk").contains("\"has_location_level\":true")

        // Configured locationId overrides level location when no match exists
        props.locationId = "sloc_override"
        val overrideMeta = puller.mapDocument("MEDUSA", json).single().externalInventoryMetaJson
        assertThat(overrideMeta).contains("sloc_override").contains("\"has_location_level\":false")

        // Missing id or variants yields empty list
        assertThat(puller.mapDocument("MEDUSA", """{"title":"no id"}""")).isEmpty()
        assertThat(puller.mapDocument("MEDUSA", """{"id":"prod_empty","variants":[]}""")).isEmpty()
    }
}
