package cc.miaooo.waves.purchase.consumer

import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.purchase.service.PurchaseDraftPoolService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 销售订单取消事件消费者：
 * 入池由人工或后续包裹分仓分物流缺货确认后调用 `add-skus` 触发（销售下单时不自动入池）；
 * 订单取消时自动扣减 `OPEN` 临时单中对应需求量，归零时自动关闭。
 */
@Component
class SalesOrderDraftPoolConsumer(
    private val draftPoolService: PurchaseDraftPoolService,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = ["SalesOrderCancelled"], groupId = GROUP_ID)
    fun onSalesOrderCancelled(event: SalesOrderCancelled) {
        log.info(
            "消费 SalesOrderCancelled 事件: eventId={}, SO={}",
            event.eventId, event.payload.salesOrderCode,
        )
        draftPoolService.handleSalesOrderCancelled(event.payload.salesOrderCode)
    }

    companion object {
        const val GROUP_ID = "waves-purchase"
    }
}
