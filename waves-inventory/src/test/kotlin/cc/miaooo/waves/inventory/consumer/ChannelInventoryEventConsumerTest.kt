package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.GoodsListingChangeType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.GoodsListingChangedPayload
import cc.miaooo.waves.common.event.InventoryAvailableChanged
import cc.miaooo.waves.common.event.InventoryAvailableChangedPayload
import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import cc.miaooo.waves.inventory.entity.RecalcQueueStatus
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryLogicalInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemorySellableInventorySnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemorySellableRecalcQueueRepository
import cc.miaooo.waves.inventory.repository.InMemoryShopSkuInventoryRuleRepository
import cc.miaooo.waves.inventory.service.ChannelRecalcTrigger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ChannelInventoryEventConsumerTest {

    private lateinit var queueRepo: InMemorySellableRecalcQueueRepository
    private lateinit var consumer: ChannelInventoryEventConsumer

    @BeforeEach
    fun setUp() {
        queueRepo = InMemorySellableRecalcQueueRepository()
        val trigger = ChannelRecalcTrigger(
            queueRepository = queueRepo,
            inventoryRepository = InMemoryInventoryRepository(),
            logicalInventoryRepository = InMemoryLogicalInventoryRepository(),
            skuRuleRepository = InMemoryShopSkuInventoryRuleRepository(),
            snapshotRepository = InMemorySellableInventorySnapshotRepository(),
            properties = ChannelInventoryProperties(debounceMs = 2000L, maxWaitMs = 10000L),
        )
        consumer = ChannelInventoryEventConsumer(trigger)
    }

    @Test
    fun `InventoryAvailableChanged and GoodsListingChanged enqueue matching SKUs and ignore unlinked drafts`() {
        consumer.onInventoryAvailableChanged(
            InventoryAvailableChanged(
                aggregateId = "SKU-1",
                payload = InventoryAvailableChangedPayload(
                    warehouseCode = "WH-1",
                    skuCode = "SKU-1",
                    txType = InventoryTxType.PURCHASE_INBOUND,
                    availableBefore = 0,
                    availableAfter = 20,
                    referenceCode = "IB-1",
                    referenceType = "RECEIVE_ORDER",
                ),
            ),
        )
        val e1 = queueRepo.findBySkuCode("SKU-1")
        assertNotNull(e1)
        assertEquals(ChannelRecalcTriggerReason.INVENTORY_CHANGED, e1!!.reason)
        assertEquals(RecalcQueueStatus.PENDING, e1.status)

        // SKU rebind emits event for previousRelatedSkuCode as aggregateId
        consumer.onGoodsListingChanged(
            GoodsListingChanged(
                aggregateId = "SKU-OLD",
                payload = GoodsListingChangedPayload(
                    goodsId = 1L,
                    shopCode = "SHOP-A",
                    platformSku = "PSKU-1",
                    salesPlatform = "AMAZON",
                    salesStatus = SalesStatus.ON_SALE,
                    relatedSkuCode = "SKU-NEW",
                    previousRelatedSkuCode = "SKU-OLD",
                    changeType = GoodsListingChangeType.SKU_LINKED,
                ),
            ),
        )
        assertEquals(ChannelRecalcTriggerReason.GOODS_CHANGED, queueRepo.findBySkuCode("SKU-OLD")?.reason)

        // Generic event without SKU aggregateId still enqueues relatedSkuCode
        consumer.onGoodsListingChanged(
            GoodsListingChanged(
                aggregateId = "PSKU-2",
                payload = GoodsListingChangedPayload(
                    goodsId = 2L,
                    shopCode = "SHOP-A",
                    platformSku = "PSKU-2",
                    salesPlatform = "AMAZON",
                    salesStatus = SalesStatus.DRAFT,
                    relatedSkuCode = "SKU-2",
                    previousRelatedSkuCode = null,
                    changeType = GoodsListingChangeType.CREATED,
                ),
            ),
        )
        assertNotNull(queueRepo.findBySkuCode("SKU-2"))

        // Unlinked listing ignored cleanly
        consumer.onGoodsListingChanged(
            GoodsListingChanged(
                aggregateId = "PSKU-UNLINKED",
                payload = GoodsListingChangedPayload(
                    goodsId = 3L,
                    shopCode = "SHOP-A",
                    platformSku = "PSKU-UNLINKED",
                    salesPlatform = "AMAZON",
                    salesStatus = SalesStatus.DRAFT,
                    relatedSkuCode = null,
                    previousRelatedSkuCode = null,
                    changeType = GoodsListingChangeType.SHOP_BOUND,
                ),
            ),
        )
        assertNull(queueRepo.findBySkuCode("PSKU-UNLINKED"))
    }
}
