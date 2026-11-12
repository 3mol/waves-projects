package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.transfer.service.BoxService
import cc.miaooo.waves.transfer.service.TransferOrderService
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions

/**
 * 纯单测（不启 Spring / Kafka）：验证消费端不再吞异常，
 * 且无论箱标记成败，所属调拨单都会做一次状态评估。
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

    private fun box(boxCode: String, toCode: String) = ShipmentBoxPayload(
        boxCode = boxCode,
        transferOrderCode = toCode,
        items = listOf(TransferItemSnapshot("SKU-1", 10)),
    )

    @Test
    fun `all boxes delivered - refreshes each transfer order, no exception`() {
        consumer.onShipmentCompleted(event(box("B1", "TO-1"), box("B2", "TO-1")))

        verify(boxService).markDelivered("B1")
        verify(boxService).markDelivered("B2")
        verify(transferOrderService).refreshStatus("TO-1")
        verifyNoMoreInteractions(transferOrderService)
    }

    @Test
    fun `box failure - transfer order still gets a status evaluation and exception propagates`() {
        `when`(boxService.markDelivered("B1")).thenThrow(RuntimeException("box not found"))

        assertThatThrownBy { consumer.onShipmentCompleted(event(box("B1", "TO-1"))) }
            .isInstanceOf(RuntimeException::class.java)
            .hasMessage("box not found")

        // 失败箱所属调拨单也必须被评估一次（此前 transferCode 只在成功后收集）
        verify(transferOrderService).refreshStatus("TO-1")
    }

    @Test
    fun `one box fails after another succeeds - both codes refreshed, exception propagates`() {
        // 重试路径：B1 已成功标记，B2 失败 → 整条事件重投（markDelivered 幂等）或最终进 DLT
        `when`(boxService.markDelivered("B2")).thenThrow(RuntimeException("downstream 5xx"))

        assertThatCode {
            consumer.onShipmentCompleted(event(box("B1", "TO-1"), box("B2", "TO-2")))
        }.isInstanceOf(RuntimeException::class.java)

        verify(transferOrderService).refreshStatus("TO-1")
        verify(transferOrderService).refreshStatus("TO-2")
    }
}
