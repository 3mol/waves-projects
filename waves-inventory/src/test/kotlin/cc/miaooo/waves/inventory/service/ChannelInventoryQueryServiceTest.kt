package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.inventory.entity.LogicalInventory
import cc.miaooo.waves.inventory.entity.LogicalInventoryFlow
import cc.miaooo.waves.inventory.entity.SellableInventorySnapshot
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.entity.Warehouse
import cc.miaooo.waves.inventory.repository.InMemoryLogicalInventoryFlowRepository
import cc.miaooo.waves.inventory.repository.InMemoryLogicalInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemorySellableInventorySnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.time.LocalDateTime

class ChannelInventoryQueryServiceTest {

    @Test
    fun `lists logical inventory, flows, sellable snapshots, and cross-pool overlaps`() {
        val logicalRepo = InMemoryLogicalInventoryRepository()
        val flowRepo = InMemoryLogicalInventoryFlowRepository()
        val snapshotRepo = InMemorySellableInventorySnapshotRepository()
        val shopRuleRepo = InMemoryShopInventoryRuleRepository()
        val whRepo = InMemoryWarehouseRepository()
        val queryService = ChannelInventoryQueryService(
            logicalRepo,
            flowRepo,
            snapshotRepo,
            shopRuleRepo,
            whRepo,
            WarehouseScopeResolver(),
        )

        logicalRepo.save(
            LogicalInventory().apply {
                shopCode = "SHOP-A"
                skuCode = "SKU-1"
                scopeKey = "GLOBAL"
                logicalMode = LogicalStockMode.SHARED_POOL
                centralQty = 100
                allocatedQty = 60
                ratioNormalized = false
                calcVersion = 2
            },
        )
        flowRepo.save(
            LogicalInventoryFlow().apply {
                shopCode = "SHOP-A"
                skuCode = "SKU-1"
                scopeKey = "GLOBAL"
                logicalMode = LogicalStockMode.SHARED_POOL
                qtyBefore = 0
                qtyAfter = 60
                delta = 60
                centralQty = 100
                triggerReason = ChannelRecalcTriggerReason.INVENTORY_CHANGED
                referenceCode = "IB-1"
            },
        )
        snapshotRepo.save(
            SellableInventorySnapshot().apply {
                shopCode = "SHOP-A"
                platformSku = "PSKU-1"
                skuCode = "SKU-1"
                salesPlatform = SalesPlatform.AMAZON
                sellableSource = SellableStockSource.LOGICAL
                scopeKey = "GLOBAL"
                baseQty = 60
                safetyStock = 5
                sellableQty = 55
                lastDispatchedQty = 55
                reportVersion = 1L
                lastCalculatedAt = LocalDateTime.of(2026, 12, 7, 10, 0)
            },
        )
        whRepo.save(Warehouse().apply { code = "WH-1"; name = "主仓"; regionCode = "NA"; status = 1 })
        shopRuleRepo.save(ShopInventoryRule().apply { shopCode = "SHOP-A"; logicalStockMode = LogicalStockMode.SHARED_POOL })
        shopRuleRepo.save(
            ShopInventoryRule().apply {
                shopCode = "SHOP-B"
                logicalStockMode = LogicalStockMode.EXCLUSIVE
                warehouseRegionsJson = """["NA"]"""
            },
        )

        val logicalPage = queryService.listLogicalInventory("shop-a", "SKU-1", "GLOBAL", PageRequest.of(0, 10))
        assertEquals(1L, logicalPage.total)
        assertEquals(60, logicalPage.content.single().allocatedQty)

        val flowPage = queryService.listLogicalFlows("shop-a", "SKU-1", PageRequest.of(0, 10))
        assertEquals(1L, flowPage.total)
        assertEquals(ChannelRecalcTriggerReason.INVENTORY_CHANGED, flowPage.content.single().triggerReason)

        val sellableResp = queryService.querySellableSnapshots("shop-a", "SKU-1", "PSKU-1", PageRequest.of(0, 10))
        assertEquals(1L, sellableResp.snapshots.total)
        assertEquals(55, sellableResp.snapshots.content.single().sellableQty)
        assertEquals(1, sellableResp.crossPoolWarnings.size)

        val overlaps = queryService.listCrossPoolOverlaps()
        assertEquals(1, overlaps.size)
        assertEquals(listOf("WH-1"), overlaps.single().overlappingWarehouseCodes)
    }
}
