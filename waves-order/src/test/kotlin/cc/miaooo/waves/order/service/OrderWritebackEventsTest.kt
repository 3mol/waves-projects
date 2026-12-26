package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.common.event.SalesPackageHandedOver
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.client.dto.ShipmentClientResponse
import cc.miaooo.waves.order.dto.HandoverRequest
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.entity.Package
import cc.miaooo.waves.order.entity.PackageItem
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.entity.SalesOrderItem
import cc.miaooo.waves.order.repository.InMemoryPackageRepository
import cc.miaooo.waves.order.repository.InMemorySalesOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.math.BigDecimal

class OrderWritebackEventsTest {

    private class RecordingPublisher(override val isTransactional: Boolean = true) : EventPublisher {
        val events = mutableListOf<DomainEvent<*, *>>()
        override fun publish(event: DomainEvent<*, *>) {
            events.add(event)
        }
    }

    @Test
    fun `PackageService handover publishes SalesPackageHandedOver with deterministic multi-line SKU split`() {
        val packageRepo = InMemoryPackageRepository()
        val salesOrderRepo = InMemorySalesOrderRepository()
        val fulfillmentService = Mockito.mock(FulfillmentOrderService::class.java)
        val logisticsClient = Mockito.mock(LogisticsFeignClient::class.java)
        val publisher = RecordingPublisher()

        val order = salesOrderRepo.save(
            SalesOrder().apply {
                salesOrderCode = "MEDUSA-ord_1"
                platformOrderNo = "ord_1"
                shopCode = "MEDUSA"
                salesPlatform = SalesPlatform.INDEPENDENT
                status = SalesOrderStatus.FULFILLING
                items = mutableListOf(
                    SalesOrderItem(platformSku = "PSKU-A", productSku = "SKU-COMMON", quantity = 1, unitPrice = BigDecimal.TEN),
                    SalesOrderItem(platformSku = "PSKU-B", productSku = "SKU-COMMON", quantity = 2, unitPrice = BigDecimal.TEN),
                )
            },
        )
        packageRepo.save(
            Package().apply {
                packageCode = "PKG-1"
                fulfillmentOrderCode = "FO-1"
                status = PackageStatus.PACKED
                items = mutableListOf(PackageItem("SKU-COMMON", 2))
            },
        )
        Mockito.`when`(fulfillmentService.findByCode("FO-1")).thenReturn(
            FulfillmentOrder().apply {
                fulfillmentOrderCode = "FO-1"
                salesOrderCode = order.salesOrderCode
                warehouseCode = "WH-1"
                status = FulfillmentStatus.PACKED
            },
        )
        val req = HandoverRequest(channelCode = "DHL", destinationCountry = "US", destinationZone = "Z1")
        Mockito.`when`(
            logisticsClient.createShipment(
                CreateShipmentRequest(
                    shipmentCode = "SHP-PKG-1",
                    packageCode = "PKG-1",
                    channelCode = "DHL",
                    destinationCountry = "US",
                    destinationZone = "Z1",
                    logisticsAttributes = emptyList(),
                    weight = null,
                ),
            ),
        ).thenReturn(
            ResponseDto.success(
                ShipmentClientResponse(
                    shipmentCode = "SHP-PKG-1",
                    packageCode = "PKG-1",
                    channelCode = "DHL-EXP",
                    trackingNo = "TRK-123456",
                ),
            ),
        )

        val service = PackageService(packageRepo, fulfillmentService, logisticsClient, salesOrderRepo, publisher)
        val resp = service.handover("PKG-1", req)

        assertThat(resp.status).isEqualTo(PackageStatus.HANDED_OVER)
        assertThat(publisher.events).hasSize(1)
        val evt = publisher.events.single() as SalesPackageHandedOver
        assertThat(evt.aggregateId).isEqualTo("MEDUSA:PKG-1")
        assertThat(evt.payload.platformOrderNo).isEqualTo("ord_1")
        assertThat(evt.payload.channelCode).isEqualTo("DHL-EXP")
        assertThat(evt.payload.trackingNo).isEqualTo("TRK-123456")
        assertThat(evt.payload.items).hasSize(2)
        assertThat(evt.payload.items[0].platformSku).isEqualTo("PSKU-A")
        assertThat(evt.payload.items[0].quantity).isEqualTo(1)
        assertThat(evt.payload.items[1].platformSku).isEqualTo("PSKU-B")
        assertThat(evt.payload.items[1].quantity).isEqualTo(1)
    }

    @Test
    fun `SalesOrderService cancel publishes SalesOrderCancelled on success and skips when shipped fulfillment exists`() {
        val salesOrderRepo = InMemorySalesOrderRepository()
        val fulfillmentService = Mockito.mock(FulfillmentOrderService::class.java)
        val goodsClient = Mockito.mock(GoodsFeignClient::class.java)
        val publisher = RecordingPublisher()
        val service = SalesOrderService(salesOrderRepo, goodsClient, fulfillmentService, publisher)

        val okOrder = salesOrderRepo.save(
            SalesOrder().apply {
                salesOrderCode = "MEDUSA-ord_ok"
                platformOrderNo = "ord_ok"
                shopCode = "MEDUSA"
                salesPlatform = SalesPlatform.INDEPENDENT
                status = SalesOrderStatus.PENDING
            },
        )
        Mockito.`when`(fulfillmentService.findBySalesOrderCode(okOrder.salesOrderCode)).thenReturn(emptyList())

        val cancelled = service.cancel(okOrder.salesOrderCode)
        assertThat(cancelled.status).isEqualTo(SalesOrderStatus.CANCELLED)
        assertThat(publisher.events).hasSize(1)
        val evt = publisher.events.single() as SalesOrderCancelled
        assertThat(evt.aggregateId).isEqualTo("MEDUSA:MEDUSA-ord_ok")
        assertThat(evt.payload.platformOrderNo).isEqualTo("ord_ok")
        assertThat(evt.payload.shopCode).isEqualTo("MEDUSA")

        // Order with shipped fulfillment cannot cancel and emits NO event
        publisher.events.clear()
        val shippedOrder = salesOrderRepo.save(
            SalesOrder().apply {
                salesOrderCode = "MEDUSA-ord_ship"
                platformOrderNo = "ord_ship"
                shopCode = "MEDUSA"
                salesPlatform = SalesPlatform.INDEPENDENT
                status = SalesOrderStatus.FULFILLING
            },
        )
        Mockito.`when`(fulfillmentService.findBySalesOrderCode(shippedOrder.salesOrderCode)).thenReturn(
            listOf(
                FulfillmentOrder().apply {
                    fulfillmentOrderCode = "FO-SHIP"
                    salesOrderCode = shippedOrder.salesOrderCode
                    warehouseCode = "WH-1"
                    status = FulfillmentStatus.SHIPPED
                },
            ),
        )
        assertThrows(BusinessException::class.java) { service.cancel(shippedOrder.salesOrderCode) }
        assertThat(publisher.events).isEmpty()
    }
}
