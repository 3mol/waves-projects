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
 *
 * [random] 默认 `Random.Default`，测试时可注入固定种子的 [Random] 让结果可重现
 * （见 `MockOrderFactoryTest`）。
 *
 * 单订单内 SKU 经 `distinctBy { skuCode }` 去重——若 [MockOrderProperties.itemsPerOrderMax]
 * 大于 SKU 池容量，实际 item 数会被压缩到池容量。
 */
@Component
class MockOrderFactory(private val props: MockOrderProperties) {

    var random: Random = Random.Default

    /**
     * @param skuPool 当前可用的 SKU 池（由 [SkuPoolLoader] 提供）。不能为空。
     */
    fun build(skuPool: List<String>): PlatformOrder {
        require(skuPool.isNotEmpty()) { "mock sku pool is empty" }

        val platform = props.platforms.random(random)
        val platformOrderNo = "${platform.name}-${UUID.randomUUID()}"
        val salesOrderCode = "${props.codePrefix}${UUID.randomUUID()}"

        val itemCount = random.nextInt(
            props.itemsPerOrderMin.coerceAtLeast(1),
            props.itemsPerOrderMax + 1,
        )
        val items = (1..itemCount).map {
            val sku = skuPool.random(random)
            val qty = random.nextInt(props.qtyMin, props.qtyMax + 1)
            PlatformOrderItem(skuCode = sku, quantity = qty, unitPrice = randomPrice())
        }.distinctBy { it.skuCode }

        return PlatformOrder(
            salesOrderCode = salesOrderCode,
            platformOrderNo = platformOrderNo,
            salesPlatform = platform,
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
