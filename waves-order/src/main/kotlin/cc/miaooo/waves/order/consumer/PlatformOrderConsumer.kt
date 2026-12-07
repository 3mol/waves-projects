package cc.miaooo.waves.order.consumer

import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderItemRequest
import cc.miaooo.waves.order.service.SalesOrderService
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 消费 [PlatformOrderReceived] 事件，幂等创建销售订单。
 *
 * - `groupId = waves-order`：所有实例共享 group，Kafka 自动做 partition 级负载均衡。
 * - 不吞异常：goods 瞬时不可达（GOODS_UNAVAILABLE）与确定性业务失败（SKU 未在售等
 *   BusinessException）都直接上抛，由 `EventingConsumerAutoConfiguration` 的
 *   `DefaultErrorHandler` 统一处理——重试 3 次后投递 DLT，失败可查可重放，
 *   不再静默丢事件（offset 提交后订单永久丢失）。
 * - 幂等由 [SalesOrderService.createIfAbsent] 保证：Kafka 重投递同一事件不会重复创建订单。
 */
@Component
class PlatformOrderConsumer(
    private val salesOrderService: SalesOrderService,
) {

    @KafkaListener(topics = ["PlatformOrderReceived"], groupId = GROUP_ID)
    fun onPlatformOrder(event: PlatformOrderReceived) {
        val p = event.payload
        val req = CreateSalesOrderRequest(
            salesOrderCode = p.salesOrderCode,
            platformOrderNo = p.platformOrderNo,
            shopCode = p.shopCode,
            salesPlatform = p.salesPlatform,
            items = p.items.map {
                SalesOrderItemRequest(
                    platformSku = it.platformSku,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice,
                )
            },
        )
        salesOrderService.createIfAbsent(req)
    }

    private companion object {
        const val GROUP_ID = "waves-order"
    }
}
