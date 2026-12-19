package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.InMemoryTransferInTransitCostRepository
import cc.miaooo.waves.inventory.service.InventoryCostCommandHandler
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import java.math.BigDecimal

class TransferCompletedConsumerTest {

    @Test
    fun `logs nothing and does not increment metric when all transit records are capitalized`() {
        val transitRepo = InMemoryTransferInTransitCostRepository()
        transitRepo.save(
            TransferInTransitCost().apply {
                shipmentCode = "MPS-1"
                transferOrderCode = "TO-1"
                fromWarehouseCode = "WH-A"
                toWarehouseCode = "WH-B"
                skuCode = "SKU-1"
                quantity = 5
                goodsCostBase = BigDecimal("100.00")
                status = TransferTransitCostStatus.CAPITALIZED
            },
        )
        val handler = mock(InventoryCostCommandHandler::class.java)
        val consumer = TransferCompletedConsumer(transitRepo, handler)

        consumer.onTransferCompleted(
            TransferCompleted(
                aggregateId = "TO-1",
                payload = TransferCompletedPayload("TO-1", "WH-A", "WH-B", listOf(TransferItemSnapshot("SKU-1", 5))),
            ),
        )

        verify(handler, never()).recordStrandedTransitMetric("TO-1", 1)
    }

    @Test
    fun `increments stranded transit metric when IN_TRANSIT records remain on TransferCompleted`() {
        val transitRepo = InMemoryTransferInTransitCostRepository()
        transitRepo.save(
            TransferInTransitCost().apply {
                shipmentCode = "MPS-2"
                transferOrderCode = "TO-2"
                fromWarehouseCode = "WH-A"
                toWarehouseCode = "WH-B"
                skuCode = "SKU-1"
                quantity = 5
                goodsCostBase = BigDecimal("100.00")
                status = TransferTransitCostStatus.IN_TRANSIT
            },
        )
        val handler = mock(InventoryCostCommandHandler::class.java)
        val consumer = TransferCompletedConsumer(transitRepo, handler)

        consumer.onTransferCompleted(
            TransferCompleted(
                aggregateId = "TO-2",
                payload = TransferCompletedPayload("TO-2", "WH-A", "WH-B", listOf(TransferItemSnapshot("SKU-1", 5))),
            ),
        )

        verify(handler).recordStrandedTransitMetric("TO-2", 1)
    }
}
