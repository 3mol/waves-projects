package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.entity.Warehouse
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest

class CentralInventoryServiceTest {

    private lateinit var inventoryRepo: InMemoryInventoryRepository
    private lateinit var warehouseRepo: InMemoryWarehouseRepository
    private lateinit var service: CentralInventoryService

    @BeforeEach
    fun setUp() {
        inventoryRepo = InMemoryInventoryRepository()
        warehouseRepo = InMemoryWarehouseRepository()
        service = CentralInventoryService(inventoryRepo, warehouseRepo, WarehouseScopeResolver())

        warehouseRepo.save(Warehouse().apply { code = "WH-US-1"; name = "美西1仓"; regionCode = "NA"; status = 1 })
        warehouseRepo.save(Warehouse().apply { code = "WH-US-2"; name = "停用仓"; regionCode = "NA"; status = 0 })
        warehouseRepo.save(Warehouse().apply { code = "WH-DE-1"; name = "德国仓"; regionCode = "EU"; status = 1 })

        inventoryRepo.save(Inventory().apply { warehouseCode = "WH-US-1"; skuCode = "SKU-A"; availableQty = 30; lockedQty = 5 })
        inventoryRepo.save(Inventory().apply { warehouseCode = "WH-US-2"; skuCode = "SKU-A"; availableQty = 99 })
        inventoryRepo.save(Inventory().apply { warehouseCode = "WH-DE-1"; skuCode = "SKU-A"; availableQty = 20; inTransitQty = 3 })
        inventoryRepo.save(Inventory().apply { warehouseCode = "WH-US-1"; skuCode = "SKU-B"; availableQty = 15; unavailableQty = 2 })
    }

    @Test
    fun `queryCentralInventory aggregates only enabled warehouses across global, region, and whitelist scopes`() {
        val globalPage = service.queryCentralInventory(skuCode = null, pageable = PageRequest.of(0, 10))
        assertEquals(2L, globalPage.total)
        val skuA = globalPage.content[0]
        assertEquals("SKU-A", skuA.skuCode)
        assertEquals("GLOBAL", skuA.scopeKey)
        assertEquals(50, skuA.centralAvailableQty) // WH-US-2 disabled excluded
        assertEquals(5, skuA.totalLockedQty)
        assertEquals(3, skuA.totalInTransitQty)
        assertEquals(listOf("WH-DE-1", "WH-US-1"), skuA.warehouses.map { it.warehouseCode })

        val naSkuA = service.queryCentralInventory(
            skuCode = "SKU-A",
            warehouseRegions = listOf("NA"),
            pageable = PageRequest.of(0, 10),
        )
        assertEquals(1L, naSkuA.total)
        assertEquals("REGION:NA", naSkuA.content.single().scopeKey)
        assertEquals(30, naSkuA.content.single().centralAvailableQty)

        val whPage = service.queryCentralInventory(
            skuCode = null,
            warehouseRegions = listOf("NA"),
            warehouseCodes = listOf("WH-DE-1"),
            pageable = PageRequest.of(0, 10),
        )
        assertEquals("WH:WH-DE-1", whPage.content.single().scopeKey)
        assertEquals(20, whPage.content.single().centralAvailableQty)
    }

    @Test
    fun `computeCentralQty returns 0 when enabled warehouse list is empty`() {
        val qty = service.computeCentralQty("SKU-A", emptyList(), inventoryRepo.findAll())
        assertEquals(0, qty)
    }
}
