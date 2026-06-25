package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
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
import cc.miaooo.waves.transfer.dto.TransferOrderResponse
import cc.miaooo.waves.transfer.service.BoxService
import cc.miaooo.waves.transfer.service.TransferOrderService
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.context.EmbeddedKafka
import org.springframework.test.context.TestPropertySource
import java.math.BigDecimal
import java.time.Duration

/**
 * Drives a real Spring context with embedded Kafka. Verifies that publishing a ShipmentCompleted
 * event causes the consumer to flip Box.status to DELIVERED and push TransferOrder to COMPLETED.
 *
 * Feign clients are mocked out via @MockBean so the test doesn't need running neighbors.
 */
@SpringBootTest
@EmbeddedKafka(
    partitions = 1,
    topics = ["ShipmentCompleted"],
    bootstrapServersProperty = "spring.kafka.bootstrap-servers"
)
@TestPropertySource(properties = [
    "spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer",
    "spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer",
    "spring.kafka.consumer.group-id=waves-transfer-test",
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
    "spring.kafka.consumer.value-deserializer=org.springframework.kafka.support.serializer.JsonDeserializer",
    "spring.kafka.consumer.properties.spring.json.trusted.packages=cc.miaooo.waves.common.*",
])
@Tag("integration")
class TransferShipmentConsumerTest {

    @Autowired private lateinit var kafkaTemplate: KafkaTemplate<String, Any>
    @Autowired private lateinit var boxService: BoxService
    @Autowired private lateinit var transferOrderService: TransferOrderService

    @MockBean private lateinit var inventoryFeignClient: InventoryFeignClient
    @MockBean private lateinit var logisticsFeignClient: LogisticsFeignClient

    @Test
    fun `ShipmentCompleted marks boxes DELIVERED and pushes transfer to COMPLETED`() {
        val toCode = "TO-K-${System.nanoTime()}"
        val boxCode = "BOX-K-${System.nanoTime()}"
        val shipmentCode = "MPS-K-${System.nanoTime()}"
        stubFeigns(shipmentCode)

        // 准备：DRAFT → CONFIRMED → 装箱 → 交运（IN_TRANSIT）
        transferOrderService.create(
            CreateTransferOrderRequest(
                transferOrderCode = toCode,
                fromWarehouseCode = "WH-A",
                toWarehouseCode = "WH-B",
                items = listOf(TransferItemRequest("SKU-1", 10))
            )
        )
        transferOrderService.confirm(toCode)
        transferOrderService.addBox(
            toCode,
            cc.miaooo.waves.transfer.dto.AddBoxRequest(
                boxCode = boxCode,
                items = listOf(cc.miaooo.waves.common.dto.SkuQty("SKU-1", 10))
            )
        )
        val dispatchResp = transferOrderService.dispatch(
            DispatchRequest(boxCodes = listOf(boxCode), channelCode = "DHL")
        )
        assertThat(dispatchResp.shipmentCode).isEqualTo(shipmentCode)

        // 发布 ShipmentCompleted
        val payload = ShipmentCompletedPayload(
            shipmentCode = shipmentCode,
            destinationWarehouseCode = "WH-B",
            boxes = listOf(
                ShipmentBoxPayload(
                    boxCode = boxCode,
                    transferOrderCode = toCode,
                    items = listOf(TransferItemSnapshot("SKU-1", 10))
                )
            )
        )
        kafkaTemplate.send("ShipmentCompleted", shipmentCode, ShipmentCompleted(shipmentCode, payload)).get()

        // 异步断言
        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(500)).untilAsserted {
            val box = boxService.findByCode(boxCode)
            assertThat(box?.status?.name).isEqualTo("DELIVERED")
            val order: TransferOrderResponse = transferOrderService.getByCode(toCode)
            assertThat(order.status.name).isEqualTo("COMPLETED")
            assertThat(order.items[0].deliveredQuantity).isEqualTo(10)
        }
    }

    @Test
    fun `partial shipment completion leaves transfer IN_TRANSIT`() {
        val toCode = "TO-P-${System.nanoTime()}"
        val box1 = "BOX-P1-${System.nanoTime()}"
        val box2 = "BOX-P2-${System.nanoTime()}"
        val shipmentCode = "MPS-P-${System.nanoTime()}"
        stubFeigns(shipmentCode)

        transferOrderService.create(
            CreateTransferOrderRequest(
                transferOrderCode = toCode,
                fromWarehouseCode = "WH-A",
                toWarehouseCode = "WH-B",
                items = listOf(TransferItemRequest("SKU-1", 10))
            )
        )
        transferOrderService.confirm(toCode)
        transferOrderService.addBox(toCode, cc.miaooo.waves.transfer.dto.AddBoxRequest(box1, listOf(cc.miaooo.waves.common.dto.SkuQty("SKU-1", 4))))
        transferOrderService.addBox(toCode, cc.miaooo.waves.transfer.dto.AddBoxRequest(box2, listOf(cc.miaooo.waves.common.dto.SkuQty("SKU-1", 6))))
        transferOrderService.dispatch(DispatchRequest(boxCodes = listOf(box1, box2), channelCode = "DHL"))

        // 仅签收第一箱
        val payload = ShipmentCompletedPayload(
            shipmentCode = shipmentCode,
            destinationWarehouseCode = "WH-B",
            boxes = listOf(
                ShipmentBoxPayload(box1, toCode, listOf(TransferItemSnapshot("SKU-1", 4)))
            )
        )
        kafkaTemplate.send("ShipmentCompleted", shipmentCode, ShipmentCompleted(shipmentCode, payload)).get()

        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(500)).untilAsserted {
            val deliveredBox = boxService.findByCode(box1)
            assertThat(deliveredBox?.status?.name).isEqualTo("DELIVERED")
            val pendingBox = boxService.findByCode(box2)
            assertThat(pendingBox?.status?.name).isEqualTo("DISPATCHED")
        }
        // 第一箱已签收但第二箱未签收，调拨单保持 IN_TRANSIT
        val order = transferOrderService.getByCode(toCode)
        assertThat(order.status.name).isEqualTo("IN_TRANSIT")
        assertThat(order.items[0].deliveredQuantity).isEqualTo(4)
    }

    private fun stubFeigns(shipmentCode: String) {
        `when`(inventoryFeignClient.getWarehouseByCode(anyString()))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "stub")))
        `when`(inventoryFeignClient.getInventory(anyString(), anyString()))
            .thenReturn(
                ResponseDto.success(
                    cc.miaooo.waves.inventory.client.dto.InventoryClientResponse(availableQty = 100)
                )
            )
        `when`(inventoryFeignClient.createOutboundOrder(any(CreateOutboundOrderRequest::class.java) ?: dummyOutbound()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.confirmPartialOutboundOrder(anyString(), any(cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest::class.java) ?: dummyConfirmPartial()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.createInboundOrder(any(CreateInboundOrderRequest::class.java) ?: dummyInbound()))
            .thenReturn(ResponseDto.success(InboundOrderClientResponse()))
        `when`(logisticsFeignClient.createMultiPackageShipment(any(CreateMultiPackageShipmentRequest::class.java) ?: dummyMps()))
            .thenReturn(
                ResponseDto.success(
                    MultiPackageShipmentClientResponse(
                        shipmentCode = shipmentCode,
                        trackingNo = "TRK-STUB"
                    )
                )
            )
    }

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
        shipmentCode = "stub", boxes = emptyList(),
        destinationWarehouseCode = "stub", channelCode = "stub",
        destinationCountry = "", destinationZone = ""
    )
}
