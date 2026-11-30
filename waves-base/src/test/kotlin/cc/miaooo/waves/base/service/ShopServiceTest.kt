package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateShopRequest
import cc.miaooo.waves.base.dto.UpdateShopRequest
import cc.miaooo.waves.base.repository.InMemoryDictItemRepository
import cc.miaooo.waves.base.repository.InMemoryDictTypeRepository
import cc.miaooo.waves.base.repository.InMemoryShopRepository
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.exception.BusinessException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest

class ShopServiceTest {

    private lateinit var shopService: ShopService

    @BeforeEach
    fun setUp() {
        val typeRepo = InMemoryDictTypeRepository()
        val itemRepo = InMemoryDictItemRepository()
        BuiltinDictSeeder(typeRepo, itemRepo).seedAll()
        val dictService = DictService(typeRepo, itemRepo)
        shopService = ShopService(InMemoryShopRepository(), dictService)
    }

    @Test
    fun createUpdateFilterAndListActiveShops() {
        val us1 = shopService.create(
            CreateShopRequest(
                shopCode = "amz-us-01",
                shopName = "Amazon 美国主店",
                salesPlatform = SalesPlatform.AMAZON,
                countryCode = "us",
            ),
        )
        assertEquals("AMZ-US-01", us1.shopCode)
        assertEquals("US", us1.countryCode)

        shopService.create(
            CreateShopRequest(
                shopCode = "amz-de-01",
                shopName = "Amazon 德国店",
                salesPlatform = SalesPlatform.AMAZON,
                countryCode = "DE",
            ),
        )
        shopService.create(
            CreateShopRequest(
                shopCode = "shop-us-01",
                shopName = "Shopify 美国独立站",
                salesPlatform = SalesPlatform.SHOPIFY,
                countryCode = "US",
            ),
        )

        val amazonPage = shopService.list(PageRequest.of(0, 10), salesPlatform = SalesPlatform.AMAZON)
        assertEquals(2L, amazonPage.total)

        shopService.update(
            "amz-de-01",
            UpdateShopRequest(
                shopName = "Amazon 德国店（停用）",
                salesPlatform = SalesPlatform.AMAZON,
                countryCode = "DE",
                status = 0,
            ),
        )
        assertEquals(listOf("AMZ-US-01", "SHOP-US-01"), shopService.listActive().map { it.shopCode })
    }

    @Test
    fun duplicateShopCodeAndInvalidCountryAreRejected() {
        shopService.create(
            CreateShopRequest(
                shopCode = "AMZ-US-01",
                shopName = "主店",
                salesPlatform = SalesPlatform.AMAZON,
                countryCode = "US",
            ),
        )
        val dupEx = assertThrows(BusinessException::class.java) {
            shopService.create(
                CreateShopRequest(
                    shopCode = "amz-us-01",
                    shopName = "重复店",
                    salesPlatform = SalesPlatform.AMAZON,
                ),
            )
        }
        assertEquals(BusinessException.SHOP_CODE_DUPLICATE, dupEx.code)

        val countryEx = assertThrows(BusinessException::class.java) {
            shopService.create(
                CreateShopRequest(
                    shopCode = "AMZ-XX-01",
                    shopName = "非法国家店",
                    salesPlatform = SalesPlatform.AMAZON,
                    countryCode = "ZZ",
                ),
            )
        }
        assertEquals(BusinessException.DICT_ITEM_NOT_FOUND, countryEx.code)
    }

    @Test
    fun missingShopThrowsNotFound() {
        val ex = assertThrows(BusinessException::class.java) {
            shopService.getByShopCode("NO-SUCH-SHOP")
        }
        assertEquals(BusinessException.SHOP_NOT_FOUND, ex.code)
    }
}
