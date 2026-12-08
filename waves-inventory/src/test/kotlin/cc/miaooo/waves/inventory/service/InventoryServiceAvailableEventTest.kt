package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.InventoryAvailableChanged
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryTransactionRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class InventoryServiceAvailableEventTest {

    private class RecordingPublisher(override val isTransactional: Boolean) : EventPublisher {
        val events = mutableListOf<DomainEvent<*, *>>()
        override fun publish(event: DomainEvent<*, *>) {
            events.add(event)
        }
    }

    @Test
    fun `exactly the 8 availableQty-mutating paths publish InventoryAvailableChanged and the 3 non-mutating paths emit zero`() {
        val invRepo = InMemoryInventoryRepository()
        val txRepo = InMemoryInventoryTransactionRepository()
        val publisher = RecordingPublisher(isTransactional = true)
        val service = InventoryService(invRepo, txRepo, publisher)

        // 1. inbound (+100 -> 100)
        service.inbound("WH-1", "SKU-1", 100, InventoryTxType.PURCHASE_INBOUND, "IB-1", "RECEIVE_ORDER")
        // 2. lock (100 -> 80 available, +20 locked)
        service.lock("WH-1", "SKU-1", 20, "SO-1", "SALES_ORDER")
        // 3. unlock (80 -> 85 available, 20 -> 15 locked)
        service.unlock("WH-1", "SKU-1", 5, "SO-1", "SALES_ORDER")
        // Non-trigger A: outboundFromLocked (15 -> 5 locked; available stays 85)
        service.outboundFromLocked("WH-1", "SKU-1", 10, InventoryTxType.ORDER_OUTBOUND, "OB-1", "OUTBOUND_ORDER")
        // 4. outboundFromAvailable (85 -> 75)
        service.outboundFromAvailable("WH-1", "SKU-1", 10, InventoryTxType.TRANSFER_OUT, "OB-2", "OUTBOUND_ORDER")
        // Non-trigger B: inTransit (+12 inTransit; available stays 75)
        service.inTransit("WH-1", "SKU-1", 12, "TF-1", "TRANSFER_ORDER")
        // 5. inboundFromInTransit (12 -> 0 inTransit; available 75 -> 87)
        service.inboundFromInTransit("WH-1", "SKU-1", 12, "TF-1", "TRANSFER_ORDER")
        // 6. qualityHold (87 -> 77 available, +10 unavailable)
        service.qualityHold("WH-1", "SKU-1", 10, "QH-1", "QUALITY")
        // 7. qualityRelease (77 -> 82 available, 10 -> 5 unavailable)
        service.qualityRelease("WH-1", "SKU-1", 5, "QR-1", "QUALITY")
        // 8. adjust(AVAILABLE) (82 -> 90)
        service.adjust("WH-1", "SKU-1", InventoryQtyType.AVAILABLE, 8, "ADJ-1", "ADJUSTMENT")
        // Non-trigger C: adjust(LOCKED / IN_TRANSIT / UNAVAILABLE)
        service.adjust("WH-1", "SKU-1", InventoryQtyType.LOCKED, 3, "ADJ-2", "ADJUSTMENT")
        service.adjust("WH-1", "SKU-1", InventoryQtyType.IN_TRANSIT, 2, "ADJ-3", "ADJUSTMENT")
        service.adjust("WH-1", "SKU-1", InventoryQtyType.UNAVAILABLE, 1, "ADJ-4", "ADJUSTMENT")

        assertEquals(8, publisher.events.size)
        val availEvents = publisher.events.filterIsInstance<InventoryAvailableChanged>()
        assertEquals(8, availEvents.size)
        assertEquals(
            listOf(
                0 to 100,
                100 to 80,
                80 to 85,
                85 to 75,
                75 to 87,
                87 to 77,
                77 to 82,
                82 to 90,
            ),
            availEvents.map { it.payload.availableBefore to it.payload.availableAfter },
        )
        assertEquals(listOf("IB-1", "SO-1", "SO-1", "OB-2", "TF-1", "QH-1", "QR-1", "ADJ-1"), availEvents.map { it.payload.referenceCode })
        assertEquals(setOf("SKU-1"), availEvents.map { it.aggregateId }.toSet())
    }

    @Test
    fun `non-transactional publisher swallows publish errors safely`() {
        val invRepo = InMemoryInventoryRepository()
        val txRepo = InMemoryInventoryTransactionRepository()
        val failingPublisher = object : EventPublisher {
            override val isTransactional: Boolean = false
            override fun publish(event: DomainEvent<*, *>) {
                throw IllegalStateException("kafka down")
            }
        }
        val service = InventoryService(invRepo, txRepo, failingPublisher)

        // Should not throw when isTransactional = false
        service.inbound("WH-1", "SKU-1", 10, InventoryTxType.RETURN_INBOUND, "IB-2", "MANUAL")
        assertEquals(10, invRepo.findByKey("WH-1", "SKU-1")!!.availableQty)
    }
}
