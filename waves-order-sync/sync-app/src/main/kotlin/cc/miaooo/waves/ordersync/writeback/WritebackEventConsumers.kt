package cc.miaooo.waves.ordersync.writeback

import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.common.event.SalesPackageHandedOver
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class SalesPackageHandedOverConsumer(
    private val trackingWritebackService: TrackingWritebackService,
) {

    @KafkaListener(topics = ["SalesPackageHandedOver"], groupId = GROUP_ID)
    fun onPackageHandedOver(event: SalesPackageHandedOver) {
        trackingWritebackService.handlePackageHandedOver(event)
    }

    private companion object {
        const val GROUP_ID = "waves-order-sync"
    }
}

@Component
class SalesOrderCancelledConsumer(
    private val orderCancelWritebackService: OrderCancelWritebackService,
) {

    @KafkaListener(topics = ["SalesOrderCancelled"], groupId = GROUP_ID)
    fun onOrderCancelled(event: SalesOrderCancelled) {
        orderCancelWritebackService.handleOrderCancelled(event)
    }

    private companion object {
        const val GROUP_ID = "waves-order-sync"
    }
}
