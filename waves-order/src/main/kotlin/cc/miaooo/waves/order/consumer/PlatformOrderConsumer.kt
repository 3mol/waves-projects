package cc.miaooo.waves.order.consumer

import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderItemRequest
import cc.miaooo.waves.order.service.SalesOrderService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 消费 [PlatformOrderReceived] 事件，幂等创建销售订单。
 *
 * - `groupId = waves-order`：所有实例共享 group，Kafka 自动做 partition 级负载均衡。
 * - 单条消息失败不阻塞 partition：`runCatching` + warn，由 `EventingConsumerAutoConfiguration`
 *   的 `DefaultErrorHandler`（3 次重试 + DLT）兜底处理不可恢复异常。
 * - 幂等由 [SalesOrderService.createIfAbsent] 保证：Kafka 重投递同一事件不会重复创建订单。
 */
@Component
class PlatformOrderConsumer(
    private val salesOrderService: SalesOrderService,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = ["PlatformOrderReceived"], groupId = GROUP_ID)
    fun onPlatformOrder(event: PlatformOrderReceived) {
        val p = event.payload
        val req = CreateSalesOrderRequest(
            salesOrderCode = p.salesOrderCode,
            platformOrderNo = p.platformOrderNo,
            salesPlatform = p.salesPlatform,
            items = p.items.map {
                SalesOrderItemRequest(
                    skuCode = it.skuCode,
                    goodsId = null,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice,
                )
            },
        )
        runCatching { salesOrderService.createIfAbsent(req) }
            .onFailure { log.warn("consume PlatformOrderReceived failed: ${p.salesOrderCode}", it) }
    }

    private companion object {
        const val GROUP_ID = "waves-order"
    }
}
