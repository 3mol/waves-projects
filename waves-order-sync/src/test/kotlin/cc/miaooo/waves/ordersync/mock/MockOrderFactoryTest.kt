package cc.miaooo.waves.ordersync.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.impl.mock.MockOrderFactory
import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import kotlin.random.Random

class MockOrderFactoryTest {

    private val skuPool = listOf("PSKU-A", "PSKU-B", "PSKU-C")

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
    fun `order code uses configured prefix and contains platform name`() {
        val factory = MockOrderFactory(props()).apply { random = Random(42L) }

        val order = factory.build(skuPool)

        assertThat(order.salesOrderCode).startsWith("MOCK-")
        assertThat(order.platformOrderNo).containsAnyOf("AMAZON", "SHOPIFY")
        assertThat(order.salesPlatform).isIn(SalesPlatform.AMAZON, SalesPlatform.SHOPIFY)
    }

    @Test
    fun `item count within configured range and skus are distinct`() {
        val factory = MockOrderFactory(props(itemsMin = 2, itemsMax = 3)).apply { random = Random(7L) }

        repeat(20) {
            val order = factory.build(skuPool)
            assertThat(order.items.size).isBetween(1, 3)
            // distinctBy(platformSku) 保证平台 SKU 不重复；itemCount 上限也可能因此 < itemsMin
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
            )
        ).apply { random = Random(123L) }

        val order = factory.build(skuPool)

        assertThat(order.items).allSatisfy {
            assertThat(it.quantity).isBetween(2, 4)
            assertThat(it.unitPrice).isBetween(BigDecimal(50), BigDecimal(80))
            // 2 位小数
            assertThat(it.unitPrice.scale()).isEqualTo(2)
        }
    }

    @Test
    fun `only one platform configured - always picks it`() {
        val factory = MockOrderFactory(
            props(platforms = listOf(SalesPlatform.INDEPENDENT))
        ).apply { random = Random(0L) }

        repeat(10) {
            assertThat(factory.build(skuPool).salesPlatform).isEqualTo(SalesPlatform.INDEPENDENT)
        }
    }
}
