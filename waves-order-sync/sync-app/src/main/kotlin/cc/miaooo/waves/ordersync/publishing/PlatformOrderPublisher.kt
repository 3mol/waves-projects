package cc.miaooo.waves.ordersync.publishing

import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PlatformOrderItemPayload
import cc.miaooo.waves.common.event.PlatformOrderPayload
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.ordersync.PlatformOrder
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 把 [PlatformOrder] 翻译成 [PlatformOrderReceived] 领域事件并投递到 Kafka。
 *
 * - 不直接依赖 `KafkaTemplate`，只走 [EventPublisher] 端口——便于切到其他 MQ 实现。
 * - 单条订单失败不阻塞批次：catch + warn + 跳过，调用方拿到的就是「实际投递成功条数」。
 *   投递完全失败的订单会被 [cc.miaooo.waves.ordersync.scheduler.SyncSchedulingConfig] 计入 `failed` 统计。
 */
@Component
class PlatformOrderPublisher(
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 批量投递。返回成功投递的订单数（失败条数 = `orders.size - 返回值`）。
     *
     * 单条失败不影响后续条目——订单之间相互独立，无需事务边界。
     */
    fun publishAll(orders: List<PlatformOrder>): Int {
        var published = 0
        for (order in orders) {
            runCatching { publish(order) }
                .onSuccess { published++ }
                .onFailure { log.warn("publish PlatformOrderReceived failed: ${order.salesOrderCode}", it) }
        }
        return published
    }

    private fun publish(order: PlatformOrder) {
        val event = PlatformOrderReceived(
            aggregateId = order.platformOrderNo,
            payload = PlatformOrderPayload(
                salesOrderCode = order.salesOrderCode,
                platformOrderNo = order.platformOrderNo,
                salesPlatform = order.salesPlatform,
                items = order.items.map {
                    PlatformOrderItemPayload(
                        platformSku = it.platformSku,
                        quantity = it.quantity,
                        unitPrice = it.unitPrice,
                    )
                },
                placedAt = order.placedAt,
                shopCode = order.shopCode,
            ),
        )
        eventPublisher.publish(event)
    }
}
