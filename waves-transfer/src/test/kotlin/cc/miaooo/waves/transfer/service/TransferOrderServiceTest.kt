package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentClientResponse
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.DispatchRequest
import cc.miaooo.waves.transfer.dto.TransferItemRequest
import cc.miaooo.waves.transfer.repository.InMemoryBoxRepository
import cc.miaooo.waves.transfer.repository.InMemoryTransferOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

@ExtendWith(MockitoExtension::class)
class TransferOrderServiceTest {

    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient
    @Mock private lateinit var logisticsFeignClient: LogisticsFeignClient
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var boxService: BoxService
    private lateinit var service: TransferOrderService

    @BeforeEach
    fun setUp() {
        val boxRepository = InMemoryBoxRepository()
        val transferOrderRepository = InMemoryTransferOrderRepository()
        boxService = BoxService(boxRepository)
        service = TransferOrderService(transferOrderRepository, boxService, inventoryFeignClient, logisticsFeignClient, eventPublisher)
    }

    @Test
    fun `TransferCompleted is published exactly once when last box delivery transitions to COMPLETED`() {
        val toCode = "TO-1"
        stubWarehouseExists()
        stubConfirmFlow()
        stubDispatchFlow(shipmentCode = "MPS-1")

        service.create(
            CreateTransferOrderRequest(
                transferOrderCode = toCode,
                fromWarehouseCode = "WH-A",
                toWarehouseCode = "WH-B",
                items = listOf(TransferItemRequest("SKU-1", 10))
            )
        )
        service.confirm(toCode)
        service.addBox(toCode, addBoxRequest("BOX-1", "SKU-1", 4))
        service.addBox(toCode, addBoxRequest("BOX-2", "SKU-1", 6))

        // 一次性交运 2 箱 → IN_TRANSIT（不应发布事件）
        service.dispatch(
            DispatchRequest(
                boxCodes = listOf("BOX-1", "BOX-2"),
                channelCode = "DHL",
                weight = BigDecimal("1.0")
            )
        )
        verify(eventPublisher, times(0)).publish(any(DomainEvent::class.java) ?: dummyEvent())

        // 第一箱签收后仍 IN_TRANSIT，不发布
        boxService.markDelivered("BOX-1")
        service.refreshStatus(toCode)
        verify(eventPublisher, times(0)).publish(any(DomainEvent::class.java) ?: dummyEvent())

        // 第二箱签收后 → COMPLETED，发布一次
        boxService.markDelivered("BOX-2")
        service.refreshStatus(toCode)
        verify(eventPublisher, times(1)).publish(any(DomainEvent::class.java) ?: dummyEvent())

        val order = service.getByCode(toCode)
        assertThat(order.status.name).isEqualTo("COMPLETED")
        assertThat(order.items[0].deliveredQuantity).isEqualTo(10)
    }

    @Test
    fun `TransferCompleted is NOT published on partial delivery`() {
        val toCode = "TO-2"
        stubWarehouseExists()
        stubConfirmFlow()
        stubDispatchFlow(shipmentCode = "MPS-2")

        service.create(
            CreateTransferOrderRequest(
                transferOrderCode = toCode,
                fromWarehouseCode = "WH-A",
                toWarehouseCode = "WH-B",
                items = listOf(TransferItemRequest("SKU-1", 10))
            )
        )
        service.confirm(toCode)
        service.addBox(toCode, addBoxRequest("BOX-A", "SKU-1", 3))
        service.addBox(toCode, addBoxRequest("BOX-B", "SKU-1", 3))
        service.addBox(toCode, addBoxRequest("BOX-C", "SKU-1", 4))

        service.dispatch(
            DispatchRequest(
                boxCodes = listOf("BOX-A", "BOX-B", "BOX-C"),
                channelCode = "DHL"
            )
        )

        boxService.markDelivered("BOX-A")
        service.refreshStatus(toCode)
        boxService.markDelivered("BOX-B")
        service.refreshStatus(toCode)

        // 2/3 签收，不发布
        verifyNoInteractions(eventPublisher)
        val order = service.getByCode(toCode)
        assertThat(order.status.name).isEqualTo("IN_TRANSIT")
        assertThat(order.items[0].deliveredQuantity).isEqualTo(6)
    }

    // —— stubs ——

    private fun stubWarehouseExists() {
        `when`(inventoryFeignClient.getWarehouseByCode("WH-A"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-A")))
        `when`(inventoryFeignClient.getWarehouseByCode("WH-B"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-B")))
    }

    private fun stubConfirmFlow() {
        `when`(inventoryFeignClient.getInventory(anyString(), anyString()))
            .thenReturn(
                ResponseDto.success(
                    cc.miaooo.waves.inventory.client.dto.InventoryClientResponse(availableQty = 100)
                )
            )
        `when`(inventoryFeignClient.createOutboundOrder(any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
    }

    private fun stubDispatchFlow(shipmentCode: String) {
        `when`(inventoryFeignClient.confirmPartialOutboundOrder(anyString(), any(cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest::class.java) ?: dummyConfirmPartial()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.createInboundOrder(any(CreateInboundOrderRequest::class.java) ?: dummyInbound()))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        `when`(logisticsFeignClient.createMultiPackageShipment(any(CreateMultiPackageShipmentRequest::class.java) ?: dummyMps()))
            .thenReturn(
                ResponseDto.success(
                    MultiPackageShipmentClientResponse(
                        shipmentCode = shipmentCode,
                        trackingNo = "TRK-001"
                    )
                )
            )
    }

    private fun addBoxRequest(boxCode: String, sku: String, qty: Int) =
        cc.miaooo.waves.transfer.dto.AddBoxRequest(
            boxCode = boxCode,
            items = listOf(cc.miaooo.waves.common.dto.SkuQty(sku, qty))
        )

    private fun dummyOutbound() = CreateOutboundOrderRequest(
        outboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "TRANSFER", sourceCode = "stub", items = emptyList()
    )
    private fun dummyInbound() = CreateInboundOrderRequest(
        inboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "TRANSFER", sourceCode = "stub", items = emptyList()
    )
    private fun dummyConfirmPartial() =
        cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest(emptyList())
    private fun dummyMps() = CreateMultiPackageShipmentRequest(
        shipmentCode = "stub",
        boxes = emptyList(),
        destinationWarehouseCode = "stub",
        channelCode = "stub",
        destinationCountry = "",
        destinationZone = ""
    )
    private fun dummyEvent(): DomainEvent<*, *> =
        cc.miaooo.waves.common.event.TransferCompleted(
            "stub",
            cc.miaooo.waves.common.event.TransferCompletedPayload(
                transferOrderCode = "stub",
                fromWarehouseCode = "stub",
                toWarehouseCode = "stub",
                items = emptyList()
            )
        )
}
