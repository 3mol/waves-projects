package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class SellableInventoryReportConsumer(
    private val inventoryReportService: InventoryReportService,
) {

    @KafkaListener(topics = ["SellableInventoryReportRequested"], groupId = GROUP_ID)
    fun onSellableInventoryReportRequested(event: SellableInventoryReportRequested) {
        inventoryReportService.handleReportRequest(event)
    }

    private companion object {
        const val GROUP_ID = "waves-order-sync"
    }
}
