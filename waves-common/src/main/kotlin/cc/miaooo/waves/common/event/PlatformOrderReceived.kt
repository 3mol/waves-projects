package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 「平台订单已拉取」领域事件。
 *
 * 由 `waves-order-sync` 的 [cc.miaooo.waves.ordersync.publishing.PlatformOrderPublisher] 发布，
 * `waves-order` 的 `PlatformOrderConsumer` 消费幂等创建销售订单。
 *
 * Topic 名 = `PlatformOrderReceived`（沿用 [cc.miaooo.waves.eventing.KafkaEventPublisher] 默认行为）。
 * 消息 key = [aggregateId]（`platformOrderNo`），保证同一外部订单的事件落到同一 partition，
 * 消费侧按 `salesOrderCode` 幂等。
 *
 * @property aggregateId 平台侧订单号，作为 Kafka 消息 key。
 * @property payload 订单业务字段。
 */
class PlatformOrderReceived(
    override val aggregateId: String,
    override val payload: PlatformOrderPayload,
) : DomainEvent<String, PlatformOrderPayload>()

/**
 * @property salesOrderCode waves 内部销售订单编码（同步器生成）。
 * @property platformOrderNo 平台侧原始订单号。
 * @property salesPlatform 来源平台。
 * @property items 订单商品行。
 * @property placedAt 平台侧下单时间。
 * @property shopCode 归属店铺编码（兼容旧在途消息默认回落 WAVESSHOP）。
 */
data class PlatformOrderPayload(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val items: List<PlatformOrderItemPayload>,
    val placedAt: LocalDateTime,
    val shopCode: String = "WAVESSHOP",
)

/**
 * @property platformSku 平台 SKU 编码（商品刊登），需在 waves-goods 存在且 ON_SALE；订单服务消费时解析出产品 SKU。
 * @property quantity 购买数量。
 * @property unitPrice 单价。
 */
data class PlatformOrderItemPayload(
    val platformSku: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
)
