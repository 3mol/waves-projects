package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.transfer.service.TransferFulfillmentService
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyList
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

/**
 * 纯单测（不启 Spring / Kafka）：消费端不吞异常；
 * ShipmentCompleted 按 boxCode 定位履约回写（幂等），失败上抛重试/DLT。
 */
class TransferShipmentConsumerUnitTest {

    private val fulfillmentService: TransferFulfillmentService = mock(TransferFulfillmentService::class.java)
    private val consumer = TransferShipmentConsumer(fulfillmentService)

    private fun event(vararg boxes: ShipmentBoxPayload) = ShipmentCompleted(
        aggregateId = "MPS-1",
        payload = ShipmentCompletedPayload(
            shipmentCode = "MPS-1",
            destinationWarehouseCode = "WH-B",
            boxes = boxes.toList(),
        ),
    )

    private fun box(boxCode: String, toCode: String) = ShipmentBoxPayload(
        boxCode = boxCode,
        transferOrderCode = toCode,
        items = listOf(TransferItemSnapshot("SKU-1", 10)),
    )

    @Test
    fun `boxes are routed to fulfillment service by boxCode`() {
        consumer.onShipmentCompleted(event(box("B1", "TO-1"), box("B2", "TO-1")))

        verify(fulfillmentService).applyShipmentCompleted(listOf("B1", "B2"))
    }

    @Test
    fun `failure propagates for retry or DLT`() {
        `when`(fulfillmentService.applyShipmentCompleted(anyList()))
            .thenThrow(RuntimeException("downstream 5xx"))

        assertThatThrownBy { consumer.onShipmentCompleted(event(box("B1", "TO-1"))) }
            .isInstanceOf(RuntimeException::class.java)
            .hasMessage("downstream 5xx")
    }

    @Test
    fun `empty boxes - no-op`() {
        assertThatCode { consumer.onShipmentCompleted(event()) }.doesNotThrowAnyException()

        verify(fulfillmentService).applyShipmentCompleted(emptyList())
    }
}
