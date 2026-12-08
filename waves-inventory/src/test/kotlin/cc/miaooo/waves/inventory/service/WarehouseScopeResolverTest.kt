package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.entity.Warehouse
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WarehouseScopeResolverTest {

    private val objectMapper = ObjectMapper()
    private val resolver = WarehouseScopeResolver(objectMapper)

    private fun warehouse(code: String, region: String?, status: Int = 1) = Warehouse().apply {
        this.code = code
        this.name = code
        this.regionCode = region
        this.status = status
    }

    private fun rule(
        shopCode: String,
        mode: LogicalStockMode,
        regions: List<String> = emptyList(),
        codes: List<String> = emptyList(),
    ) = ShopInventoryRule().apply {
        this.shopCode = shopCode
        this.logicalStockMode = mode
        this.warehouseRegionsJson = objectMapper.writeValueAsString(regions)
        this.warehouseCodesJson = objectMapper.writeValueAsString(codes)
    }

    @Test
    fun `scope priority follows WH then REGION then GLOBAL and filters out disabled warehouses`() {
        val whUs1 = warehouse("WH-US-1", "NA", status = 1)
        val whUs2 = warehouse("WH-US-2", "NA", status = 0) // disabled
        val whDe1 = warehouse("WH-DE-1", "EU", status = 1)
        val all = listOf(whUs1, whUs2, whDe1)

        // 1. WH whitelist takes precedence over regions
        val whScope = resolver.resolveScope(listOf("WH-US-1", "WH-US-2"), listOf("EU"), all)
        assertEquals("WH:WH-US-1,WH-US-2", whScope.scopeKey)
        assertEquals(listOf("WH-US-1"), whScope.warehouses.map { it.code })

        // 2. REGION when warehouseCodes empty
        val regScope = resolver.resolveScope(emptyList(), listOf("eu", "NA"), all)
        assertEquals("REGION:EU,NA", regScope.scopeKey)
        assertEquals(listOf("WH-US-1", "WH-DE-1"), regScope.warehouses.map { it.code })

        // 3. GLOBAL fallback (and null rule)
        val globalScope = resolver.resolveScopeForRule(null, all)
        assertEquals("GLOBAL", globalScope.scopeKey)
        assertEquals(listOf("WH-US-1", "WH-DE-1"), globalScope.warehouses.map { it.code })
    }

    @Test
    fun `detectCrossPoolOverlaps identifies physical warehouse intersections across distinct pools`() {
        val warehouses = listOf(
            warehouse("WH-US-1", "NA"),
            warehouse("WH-DE-1", "EU"),
        )
        val rules = listOf(
            rule("SHOP-US", LogicalStockMode.SHARED_POOL, regions = listOf("NA")),
            rule("SHOP-GLOBAL", LogicalStockMode.EXCLUSIVE), // GLOBAL covers both WH-US-1 and WH-DE-1
            rule("SHOP-DISABLED", LogicalStockMode.DISABLED), // ignored
        )

        val overlaps = resolver.detectCrossPoolOverlaps(rules, warehouses)
        assertEquals(1, overlaps.size)
        val warning = overlaps.single()
        assertEquals("GLOBAL", warning.scopeKeyA)
        assertEquals(listOf("SHOP-GLOBAL"), warning.shopCodesA)
        assertEquals("REGION:NA", warning.scopeKeyB)
        assertEquals(listOf("SHOP-US"), warning.shopCodesB)
        assertEquals(listOf("WH-US-1"), warning.overlappingWarehouseCodes)
    }

    @Test
    fun `disjoint region pools produce zero cross-pool overlap warnings`() {
        val warehouses = listOf(
            warehouse("WH-US-1", "NA"),
            warehouse("WH-DE-1", "EU"),
        )
        val rules = listOf(
            rule("SHOP-US", LogicalStockMode.SHARED_POOL, regions = listOf("NA")),
            rule("SHOP-EU", LogicalStockMode.SHARED_POOL, regions = listOf("EU")),
        )

        val overlaps = resolver.detectCrossPoolOverlaps(rules, warehouses)
        assertTrue(overlaps.isEmpty())
    }
}
