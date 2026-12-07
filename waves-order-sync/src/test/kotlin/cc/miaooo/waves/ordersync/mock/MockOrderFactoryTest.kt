package cc.miaooo.waves.ordersync.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.impl.mock.ListingEntry
import cc.miaooo.waves.ordersync.impl.mock.MockOrderFactory
import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import kotlin.random.Random

class MockOrderFactoryTest {

    private val listings = listOf(
        ListingEntry("PSKU-A1", "AMZ-US-1", SalesPlatform.AMAZON),
        ListingEntry("PSKU-A2", "AMZ-US-1", SalesPlatform.AMAZON),
        ListingEntry("PSKU-S1", "SHP-EU-1", SalesPlatform.SHOPIFY),
        ListingEntry("PSKU-S2", "SHP-EU-1", SalesPlatform.SHOPIFY),
    )

    private fun props(
        platforms: List<SalesPlatform> = listOf(SalesPlatform.AMAZON, SalesPlatform.SHOPIFY),
        priceMin: BigDecimal = BigDecimal(10),
        priceMax: BigDecimal = BigDecimal(100),
        qtyMin: Int = 1,
        qtyMax: Int = 5,
        itemsMin: Int = 1,
        itemsMax: Int = 3,
        prefix: String = "MOCK-",
    ) = MockOrderProperties(
        enabled = true,
        platforms = platforms,
        priceMin = priceMin,
        priceMax = priceMax,
        qtyMin = qtyMin,
        qtyMax = qtyMax,
        itemsPerOrderMin = itemsMin,
        itemsPerOrderMax = itemsMax,
        codePrefix = prefix,
    )

    @Test
    fun `order groups items by shopCode and aligns salesPlatform`() {
        val factory = MockOrderFactory(props()).apply { random = Random(42L) }

        repeat(20) {
            val order = factory.build(listings)
            assertThat(order.salesOrderCode).startsWith("MOCK-")
            assertThat(order.shopCode).isIn("AMZ-US-1", "SHP-EU-1")
            if (order.shopCode == "AMZ-US-1") {
                assertThat(order.salesPlatform).isEqualTo(SalesPlatform.AMAZON)
                assertThat(order.platformOrderNo).startsWith("AMAZON-")
                assertThat(order.items.map { it.platformSku }).allSatisfy { assertThat(it).startsWith("PSKU-A") }
            } else {
                assertThat(order.salesPlatform).isEqualTo(SalesPlatform.SHOPIFY)
                assertThat(order.platformOrderNo).startsWith("SHOPIFY-")
                assertThat(order.items.map { it.platformSku }).allSatisfy { assertThat(it).startsWith("PSKU-S") }
            }
        }
    }

    @Test
    fun `item count within configured range and skus are distinct`() {
        val singleShopListings = listOf(
            ListingEntry("PSKU-A", "WAVESSHOP", SalesPlatform.INDEPENDENT),
            ListingEntry("PSKU-B", "WAVESSHOP", SalesPlatform.INDEPENDENT),
            ListingEntry("PSKU-C", "WAVESSHOP", SalesPlatform.INDEPENDENT),
        )
        val factory = MockOrderFactory(props(itemsMin = 2, itemsMax = 3)).apply { random = Random(7L) }

        repeat(20) {
            val order = factory.build(singleShopListings)
            assertThat(order.items.size).isBetween(1, 3)
            assertThat(order.items.map { it.platformSku }).doesNotHaveDuplicates()
        }
    }

    @Test
    fun `quantity and price within configured ranges`() {
        val factory = MockOrderFactory(
            props(
                priceMin = BigDecimal(50),
                priceMax = BigDecimal(80),
                qtyMin = 2,
                qtyMax = 4,
            ),
        ).apply { random = Random(123L) }

        val order = factory.build(listings)

        assertThat(order.items).allSatisfy {
            assertThat(it.quantity).isBetween(2, 4)
            assertThat(it.unitPrice).isBetween(BigDecimal(50), BigDecimal(80))
            assertThat(it.unitPrice.scale()).isEqualTo(2)
        }
    }
}
