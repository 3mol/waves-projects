package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpsertShopInventoryRuleRequest
import cc.miaooo.waves.inventory.repository.InMemoryShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

class ShopInventoryRuleServiceTest {

    private lateinit var warehouseRepo: InMemoryWarehouseRepository
    private lateinit var warehouseService: WarehouseService
    private lateinit var ruleRepo: InMemoryShopInventoryRuleRepository
    private lateinit var ruleService: ShopInventoryRuleService

    @BeforeEach
    fun setUp() {
        warehouseRepo = InMemoryWarehouseRepository()
        warehouseService = WarehouseService(warehouseRepo)
        ruleRepo = InMemoryShopInventoryRuleRepository()
        ruleService = ShopInventoryRuleService(ruleRepo, warehouseRepo)

        warehouseService.create(
            CreateWarehouseRequest(
                code = "WH-US-1",
                name = "美西仓",
                address = "LA",
                type = WarehouseType.OVERSEAS,
                countryCode = "us",
                regionCode = "na",
            ),
        )
        warehouseService.create(
            CreateWarehouseRequest(
                code = "WH-DE-1",
                name = "德国仓",
                address = "Berlin",
                type = WarehouseType.OVERSEAS,
                countryCode = "de",
                regionCode = "eu",
            ),
        )
    }

    @Test
    fun warehouseCountryRegionNormalizationAndFilteringWork() {
        val usWh = warehouseService.getByCode("WH-US-1")
        assertEquals("US", usWh.countryCode)
        assertEquals("NA", usWh.regionCode)

        val naList = warehouseService.list(PageRequest.of(0, 10), regionCode = "na")
        assertEquals(1L, naList.total)
        assertEquals("WH-US-1", naList.content.single().code)

        val badCountry = assertThrows(BusinessException::class.java) {
            warehouseService.create(
                CreateWarehouseRequest(code = "WH-BAD", name = "坏仓", countryCode = "USA"),
            )
        }
        assertEquals(BusinessException.WAREHOUSE_DICT_INVALID, badCountry.code)
    }

    @Test
    fun unconfiguredShopReturnsDefaultDisabledCentralRule() {
        val rule = ruleService.getByShopCode("amz-us-01")
        assertEquals("AMZ-US-01", rule.shopCode)
        assertEquals(LogicalStockMode.DISABLED, rule.logicalStockMode)
        assertEquals(SellableStockSource.CENTRAL, rule.sellableSource)
        assertFalse(rule.configured)
        assertFalse(rule.reportEnabled)
    }

    @Test
    fun upsertSharedPoolAndExclusiveRulesAndListAll() {
        val shared = ruleService.upsert(
            "amz-us-01",
            UpsertShopInventoryRuleRequest(
                logicalStockMode = LogicalStockMode.SHARED_POOL,
                shareRatio = BigDecimal("0.6000"),
                sellableSource = SellableStockSource.LOGICAL,
                warehouseRegions = listOf("na", "NA"),
                warehouseCodes = listOf("WH-US-1"),
                safetyStock = 5,
                reportEnabled = true,
            ),
        )
        assertTrue(shared.configured)
        assertEquals(BigDecimal("0.6000"), shared.shareRatio)
        assertEquals(listOf("NA"), shared.warehouseRegions)
        assertEquals(listOf("WH-US-1"), shared.warehouseCodes)

        val exclusive = ruleService.upsert(
            "shop-eu-01",
            UpsertShopInventoryRuleRequest(
                logicalStockMode = LogicalStockMode.EXCLUSIVE,
                shareRatio = BigDecimal("0.5000"),
                sellableSource = SellableStockSource.LOGICAL,
                warehouseRegions = listOf("EU"),
                safetyStock = 2,
                reportEnabled = true,
            ),
        )
        assertEquals(BigDecimal.ZERO, exclusive.shareRatio)
        assertEquals(listOf("AMZ-US-01", "SHOP-EU-01"), ruleService.listAll().map { it.shopCode })
    }

    @Test
    fun invalidRuleCombinationsAndMissingWarehousesAreRejected() {
        val conflict = assertThrows(BusinessException::class.java) {
            ruleService.upsert(
                "AMZ-US-01",
                UpsertShopInventoryRuleRequest(
                    logicalStockMode = LogicalStockMode.DISABLED,
                    sellableSource = SellableStockSource.LOGICAL,
                ),
            )
        }
        assertEquals(BusinessException.SHOP_RULE_INVALID, conflict.code)

        val zeroRatio = assertThrows(BusinessException::class.java) {
            ruleService.upsert(
                "AMZ-US-01",
                UpsertShopInventoryRuleRequest(
                    logicalStockMode = LogicalStockMode.SHARED_POOL,
                    shareRatio = BigDecimal.ZERO,
                    sellableSource = SellableStockSource.LOGICAL,
                ),
            )
        }
        assertEquals(BusinessException.SHOP_RULE_INVALID, zeroRatio.code)

        val missingWh = assertThrows(BusinessException::class.java) {
            ruleService.upsert(
                "AMZ-US-01",
                UpsertShopInventoryRuleRequest(
                    logicalStockMode = LogicalStockMode.DISABLED,
                    sellableSource = SellableStockSource.CENTRAL,
                    warehouseCodes = listOf("WH-NO-SUCH"),
                ),
            )
        }
        assertEquals(BusinessException.WAREHOUSE_NOT_FOUND, missingWh.code)
    }

    @Test
    fun baseReferenceValidatorRejectsInvalidShopOrDict() {
        val strictValidator = object : BaseReferenceValidator {
            override fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int) {
                if (codes.contains("BAD")) throw BusinessException(errorCode, "invalid")
            }

            override fun validateShopExists(shopCode: String) {
                if (shopCode == "UNKNOWN") throw BusinessException(BusinessException.SHOP_NOT_FOUND, "missing")
            }
        }
        val strictService = ShopInventoryRuleService(ruleRepo, warehouseRepo, strictValidator)

        val missingShop = assertThrows(BusinessException::class.java) {
            strictService.upsert("UNKNOWN", UpsertShopInventoryRuleRequest())
        }
        assertEquals(BusinessException.SHOP_NOT_FOUND, missingShop.code)

        val badRegion = assertThrows(BusinessException::class.java) {
            strictService.upsert(
                "AMZ-US-01",
                UpsertShopInventoryRuleRequest(warehouseRegions = listOf("BAD")),
            )
        }
        assertEquals(BusinessException.SHOP_RULE_INVALID, badRegion.code)
    }
}
