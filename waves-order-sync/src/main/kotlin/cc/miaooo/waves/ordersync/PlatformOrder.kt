package cc.miaooo.waves.ordersync

import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 平台订单的规范化表示——所有外部平台原始响应都映射到这一个模型，
 * 下游（publisher / consumer）只跟它打交道。
 *
 * @property salesOrderCode waves 内部销售订单编码。真实平台用 `${platform}-${platformOrderNo}`
 *   天然幂等；Mock 用 `${prefix}${UUID}`。
 * @property platformOrderNo 平台侧的原始订单号，作为 Kafka 消息 key（保证同订单事件落到同 partition）。
 * @property salesPlatform 来源平台。
 * @property shopCode 归属店铺编码（非空，全链路透传至销售订单）。
 * @property items 订单商品行，需保证 `platformSku` 在 goods 服务存在且 ON_SALE（消费侧会校验）。
 * @property placedAt 平台侧下单时间。
 */
data class PlatformOrder(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val items: List<PlatformOrderItem>,
    val placedAt: LocalDateTime,
)

/**
 * @property platformSku 平台 SKU 编码（商品刊登，Goods.platformSku），需在 goods 服务存在且 ON_SALE。
 * @property quantity 购买数量，>= 1。
 * @property unitPrice 单价，精度建议保留 2 位小数。
 */
data class PlatformOrderItem(
    val platformSku: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
)
