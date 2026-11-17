package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.transfer.entity.Box
import cc.miaooo.waves.transfer.service.BoxService
import cc.miaooo.waves.transfer.service.TransferOrderService
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

/**
 * 纯单测（不启 Spring / Kafka）：消费端不吞异常；成功签收的箱按调拨单聚合回写，
 * 失败的箱随整条事件重投（markDelivered/applyDelivered 均幂等）或最终进 DLT。
 */
class TransferShipmentConsumerUnitTest {

    private val boxService: BoxService = mock(BoxService::class.java)
    private val transferOrderService: TransferOrderService = mock(TransferOrderService::class.java)
    private val consumer = TransferShipmentConsumer(boxService, transferOrderService)

    private fun event(vararg boxes: ShipmentBoxPayload) = ShipmentCompleted(
        aggregateId = "MPS-1",
        payload = ShipmentCompletedPayload(
            shipmentCode = "MPS-1",
            destinationWarehouseCode = "WH-B",
            boxes = boxes.toList(),
        ),
    )

    private fun deliveredBox(boxCode: String, toCode: String): Box = Box().apply {
        this.boxCode = boxCode
        transferOrderCode = toCode
        shipmentCode = "MPS-1"
    }

    @Test
    fun `all boxes delivered - applies delivered per transfer order, no exception`() {
        `when`(boxService.markDelivered("B1")).thenReturn(deliveredBox("B1", "TO-1"))
        `when`(boxService.markDelivered("B2")).thenReturn(deliveredBox("B2", "TO-1"))

        consumer.onShipmentCompleted(event(payload("B1", "TO-1"), payload("B2", "TO-1")))

        verify(transferOrderService).applyShipmentDelivered(anyString(), anyMap())
    }

    @Test
    fun `box failure - exception propagates for retry, delivered boxes still applied`() {
        `when`(boxService.markDelivered("B1")).thenReturn(deliveredBox("B1", "TO-1"))
        `when`(boxService.markDelivered("B2")).thenThrow(RuntimeException("box not found"))

        assertThatThrownBy {
            consumer.onShipmentCompleted(event(payload("B1", "TO-1"), payload("B2", "TO-2")))
        }.isInstanceOf(RuntimeException::class.java)
            .hasMessage("box not found")

        // 成功箱回写一次；失败箱（TO-2）随事件重投后再回写
        verify(transferOrderService).applyShipmentDelivered(anyString(), anyMap())
    }

    @Test
    fun `mark delivered failure with no successes - nothing applied, exception propagates`() {
        `when`(boxService.markDelivered("B1")).thenThrow(RuntimeException("downstream 5xx"))

        assertThatThrownBy { consumer.onShipmentCompleted(event(payload("B1", "TO-1"))) }
            .isInstanceOf(RuntimeException::class.java)

        verify(transferOrderService, never()).applyShipmentDelivered(anyString(), anyMap())
    }

    private fun payload(boxCode: String, toCode: String) = ShipmentBoxPayload(
        boxCode = boxCode,
        transferOrderCode = toCode,
        items = listOf(TransferItemSnapshot("SKU-1", 10)),
    )
}
