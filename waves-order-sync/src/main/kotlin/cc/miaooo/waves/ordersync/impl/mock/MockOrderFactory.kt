package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.ordersync.PlatformOrder
import cc.miaooo.waves.ordersync.PlatformOrderItem
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.util.UUID
import kotlin.random.Random

/**
 * 按 [MockOrderProperties] 配置的区间随机生成单条 [PlatformOrder]。
 * 按 `shopCode` 分组抽取同一店铺在售刊登集合，保证单笔订单内所有明细同属一个非空 `shopCode` 与对应平台。
 */
@Component
class MockOrderFactory(private val props: MockOrderProperties) {

    var random: Random = Random.Default

    fun build(listings: List<ListingEntry>): PlatformOrder {
        require(listings.isNotEmpty()) { "mock platform listing pool is empty" }

        val groupedByShop = listings.groupBy { it.shopCode }
        val shopCode = groupedByShop.keys.sorted().random(random)
        val shopListings = groupedByShop.getValue(shopCode)
        val platform = shopListings.first().salesPlatform

        val platformOrderNo = "${platform.name}-${UUID.randomUUID()}"
        val salesOrderCode = "${props.codePrefix}${UUID.randomUUID()}"

        val itemCount = random.nextInt(
            props.itemsPerOrderMin.coerceAtLeast(1),
            props.itemsPerOrderMax + 1,
        )
        val items = (1..itemCount).map {
            val entry = shopListings.random(random)
            val qty = random.nextInt(props.qtyMin, props.qtyMax + 1)
            PlatformOrderItem(platformSku = entry.platformSku, quantity = qty, unitPrice = randomPrice())
        }.distinctBy { it.platformSku }

        return PlatformOrder(
            salesOrderCode = salesOrderCode,
            platformOrderNo = platformOrderNo,
            salesPlatform = platform,
            shopCode = shopCode,
            items = items,
            placedAt = LocalDateTime.now(),
        )
    }

    private fun randomPrice(): BigDecimal {
        val min = props.priceMin.toDouble()
        val max = props.priceMax.toDouble()
        val raw = if (max <= min) min else min + random.nextDouble(max - min)
        return BigDecimal.valueOf(raw).setScale(2, RoundingMode.HALF_UP)
    }
}
