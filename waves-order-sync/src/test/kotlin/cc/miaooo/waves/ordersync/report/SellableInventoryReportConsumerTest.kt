package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.event.SellableInventoryReportRequested
import cc.miaooo.waves.common.event.SellableInventoryReportRequestedPayload
import org.junit.jupiter.api.Test
import org.mockito.Mockito

class SellableInventoryReportConsumerTest {

    @Test
    fun `onSellableInventoryReportRequested delegates to InventoryReportService`() {
        val service = Mockito.mock(InventoryReportService::class.java)
        val consumer = SellableInventoryReportConsumer(service)
        val event = SellableInventoryReportRequested(
            aggregateId = "SHOP-A:PSKU-1",
            payload = SellableInventoryReportRequestedPayload(
                reportRequestId = "req-1",
                shopCode = "SHOP-A",
                platformSku = "PSKU-1",
                skuCode = "SKU-1",
                salesPlatform = SalesPlatform.AMAZON,
                sellableQty = 20,
                reportVersion = 1L,
                forceReport = false,
                sellableSource = SellableStockSource.LOGICAL,
                baseQty = 20,
                safetyStock = 0,
                triggerReason = ChannelRecalcTriggerReason.INVENTORY_CHANGED,
            ),
        )
        Mockito.`when`(service.handleReportRequest(event)).thenReturn(InventoryReportStatus.SUCCESS)

        consumer.onSellableInventoryReportRequested(event)

        Mockito.verify(service).handleReportRequest(event)
    }
}
