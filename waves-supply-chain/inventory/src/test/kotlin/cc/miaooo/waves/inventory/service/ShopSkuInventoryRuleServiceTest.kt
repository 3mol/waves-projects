package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.UpsertShopSkuInventoryRuleRequest
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.repository.InMemoryShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.InMemoryShopSkuInventoryRuleRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class ShopSkuInventoryRuleServiceTest {

    private lateinit var skuRuleRepo: InMemoryShopSkuInventoryRuleRepository
    private lateinit var shopRuleRepo: InMemoryShopInventoryRuleRepository
    private lateinit var service: ShopSkuInventoryRuleService

    @BeforeEach
    fun setUp() {
        skuRuleRepo = InMemoryShopSkuInventoryRuleRepository()
        shopRuleRepo = InMemoryShopInventoryRuleRepository()
        service = ShopSkuInventoryRuleService(skuRuleRepo, shopRuleRepo)

        shopRuleRepo.save(
            ShopInventoryRule().apply {
                shopCode = "SHOP-A"
                logicalStockMode = LogicalStockMode.SHARED_POOL
                shareRatio = BigDecimal("0.4000")
                sellableSource = SellableStockSource.LOGICAL
                safetyStock = 5
                reportEnabled = true
            },
        )
    }

    @Test
    fun `upsert, list filters, update, and delete SKU rule work end to end`() {
        val created = service.upsert(
            "shop-a",
            " SKU-1 ",
            UpsertShopSkuInventoryRuleRequest(
                modeOverride = LogicalStockMode.EXCLUSIVE,
                exclusiveQuota = 200,
                exclusivePriority = 10,
                safetyStockOverride = 2,
                reportEnabledOverride = false,
            ),
        )
        assertEquals("SHOP-A", created.shopCode)
        assertEquals("SKU-1", created.skuCode)
        assertEquals(LogicalStockMode.EXCLUSIVE, created.modeOverride)
        assertEquals(200, created.exclusiveQuota)
        assertEquals(10, created.exclusivePriority)

        service.upsert(
            "SHOP-B",
            "SKU-2",
            UpsertShopSkuInventoryRuleRequest(
                modeOverride = LogicalStockMode.SHARED_POOL,
                shareRatioOverride = BigDecimal("0.5000"),
            ),
        )

        assertEquals(2, service.list().size)
        assertEquals(1, service.list(shopCode = "shop-a").size)
        assertEquals(1, service.list(skuCode = "SKU-2").size)
        assertEquals(1, service.list(shopCode = "SHOP-A", skuCode = "SKU-1").size)

        // Update existing
        val updated = service.upsert(
            "SHOP-A",
            "SKU-1",
            UpsertShopSkuInventoryRuleRequest(
                modeOverride = LogicalStockMode.DISABLED,
                exclusiveQuota = null,
            ),
        )
        assertEquals(LogicalStockMode.DISABLED, updated.modeOverride)
        assertNull(updated.exclusiveQuota)

        // Delete
        service.delete("shop-a", "SKU-1")
        assertEquals(1, service.list().size)

        val missing = assertThrows(BusinessException::class.java) {
            service.delete("SHOP-A", "SKU-1")
        }
        assertEquals(BusinessException.SHOP_SKU_RULE_NOT_FOUND, missing.code)
    }

    @Test
    fun `invalid override configurations are rejected with SHOP_SKU_RULE_INVALID`() {
        // Blank shop/sku
        assertEquals(
            BusinessException.SHOP_SKU_RULE_INVALID,
            assertThrows(BusinessException::class.java) {
                service.upsert(" ", "SKU-1", UpsertShopSkuInventoryRuleRequest())
            }.code,
        )

        // SHARED_POOL without positive merged ratio
        assertEquals(
            BusinessException.SHOP_SKU_RULE_INVALID,
            assertThrows(BusinessException::class.java) {
                service.upsert(
                    "SHOP-UNCONFIGURED",
                    "SKU-1",
                    UpsertShopSkuInventoryRuleRequest(modeOverride = LogicalStockMode.SHARED_POOL),
                )
            }.code,
        )

        // Negative quota / out-of-range ratio / negative safety stock / negative priority
        assertEquals(
            BusinessException.SHOP_SKU_RULE_INVALID,
            assertThrows(BusinessException::class.java) {
                service.upsert("SHOP-A", "SKU-1", UpsertShopSkuInventoryRuleRequest(exclusiveQuota = -1))
            }.code,
        )
        assertEquals(
            BusinessException.SHOP_SKU_RULE_INVALID,
            assertThrows(BusinessException::class.java) {
                service.upsert("SHOP-A", "SKU-1", UpsertShopSkuInventoryRuleRequest(exclusivePriority = -1))
            }.code,
        )
        assertEquals(
            BusinessException.SHOP_SKU_RULE_INVALID,
            assertThrows(BusinessException::class.java) {
                service.upsert("SHOP-A", "SKU-1", UpsertShopSkuInventoryRuleRequest(safetyStockOverride = -1))
            }.code,
        )
        assertEquals(
            BusinessException.SHOP_SKU_RULE_INVALID,
            assertThrows(BusinessException::class.java) {
                service.upsert("SHOP-A", "SKU-1", UpsertShopSkuInventoryRuleRequest(shareRatioOverride = BigDecimal("1.5")))
            }.code,
        )
    }

    @Test
    fun `resolveEffectiveRule merges overrides and safely downgrades LOGICAL plus DISABLED to CENTRAL`() {
        val shopRule = shopRuleRepo.findByShopCode("SHOP-A")!!

        // Override mode to DISABLED -> must downgrade effectiveSellableSource to CENTRAL
        service.upsert(
            "SHOP-A",
            "SKU-DISABLED",
            UpsertShopSkuInventoryRuleRequest(modeOverride = LogicalStockMode.DISABLED),
        )
        val disabledRule = service.resolveEffectiveRule(
            "SHOP-A",
            "SKU-DISABLED",
            shopRule,
            skuRuleRepo.findByShopCodeAndSkuCode("SHOP-A", "SKU-DISABLED"),
        )
        assertEquals(LogicalStockMode.DISABLED, disabledRule.effectiveMode)
        assertEquals(SellableStockSource.CENTRAL, disabledRule.effectiveSellableSource)
        assertEquals(BigDecimal.ZERO, disabledRule.effectiveShareRatio)
        assertEquals(5, disabledRule.effectiveSafetyStock)
        assertEquals(true, disabledRule.effectiveReportEnabled)

        // Inherits SHARED_POOL + overrides ratio & safetyStock
        service.upsert(
            "SHOP-A",
            "SKU-HOT",
            UpsertShopSkuInventoryRuleRequest(
                shareRatioOverride = BigDecimal("0.7500"),
                safetyStockOverride = 12,
                reportEnabledOverride = false,
            ),
        )
        val inherited = service.resolveEffectiveRule(
            "SHOP-A",
            "SKU-HOT",
            shopRule,
            skuRuleRepo.findByShopCodeAndSkuCode("SHOP-A", "SKU-HOT"),
        )
        assertEquals(LogicalStockMode.SHARED_POOL, inherited.effectiveMode)
        assertEquals(SellableStockSource.LOGICAL, inherited.effectiveSellableSource)
        assertEquals(BigDecimal("0.7500"), inherited.effectiveShareRatio)
        assertEquals(12, inherited.effectiveSafetyStock)
        assertEquals(false, inherited.effectiveReportEnabled)
    }
}
