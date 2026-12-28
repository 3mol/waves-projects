package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateShopRequest
import cc.miaooo.waves.base.dto.UpdateShopRequest
import cc.miaooo.waves.base.repository.InMemoryDictItemRepository
import cc.miaooo.waves.base.repository.InMemoryDictTypeRepository
import cc.miaooo.waves.base.repository.InMemoryShopRepository
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.secret.AmazonPlatformSecret
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.common.secret.SecretMasker
import cc.miaooo.waves.common.secret.ShopSecretConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest

class ShopServiceTest {

    private lateinit var shopService: ShopService
    private val publishedEvents = mutableListOf<DomainEvent<*, *>>()

    @BeforeEach
    fun setUp() {
        publishedEvents.clear()
        val typeRepo = InMemoryDictTypeRepository()
        val itemRepo = InMemoryDictItemRepository()
        BuiltinDictSeeder(typeRepo, itemRepo).seedAll()
        val dictService = DictService(typeRepo, itemRepo)
        val eventPublisher = object : EventPublisher {
            override fun publish(event: DomainEvent<*, *>) {
                publishedEvents.add(event)
            }
        }
        shopService = ShopService(InMemoryShopRepository(), dictService, eventPublisher)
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

    @Test
    fun secretConfigMasksExternallyPreservesOnUpdateAndPublishesKafkaEvent() {
        val rawKey = "sk_medusa_secret_key_987654"
        val created = shopService.create(
            CreateShopRequest(
                shopCode = "medusa",
                shopName = "Medusa 独立站",
                salesPlatform = SalesPlatform.INDEPENDENT,
                secretConfig = ShopSecretConfig(
                    authorized = true,
                    secret = MedusaPlatformSecret(secretApiKey = rawKey, baseUrl = "http://medusa:9000"),
                ),
            ),
        )
        assertTrue(created.secretConfig.authorized)
        assertEquals(
            MedusaPlatformSecret(secretApiKey = SecretMasker.mask(rawKey), baseUrl = "http://medusa:9000"),
            created.secretConfig.secret,
        )

        // 创建时发布未脱敏的 ShopSecretConfigChanged 事件
        assertEquals(1, publishedEvents.size)
        val createdEvent = publishedEvents.last() as ShopSecretConfigChanged
        assertEquals("MEDUSA", createdEvent.aggregateId)
        assertTrue(createdEvent.payload.secretConfig.authorized)
        assertEquals(rawKey, (createdEvent.payload.secretConfig.secret as MedusaPlatformSecret).secretApiKey)

        // 未传 secretConfig 的普通编辑保留原有密钥与开关；修改名称同步推送事件
        val renamed = shopService.update(
            "MEDUSA",
            UpdateShopRequest(
                shopName = "Medusa 独立站 V2",
                salesPlatform = SalesPlatform.INDEPENDENT,
                status = 1,
                secretConfig = null,
            ),
        )
        assertTrue(renamed.secretConfig.authorized)
        assertEquals(2, publishedEvents.size)
        val renamedEvent = publishedEvents.last() as ShopSecretConfigChanged
        assertEquals("Medusa 独立站 V2", renamedEvent.payload.shopName)
        assertEquals(rawKey, (renamedEvent.payload.secretConfig.secret as MedusaPlatformSecret).secretApiKey)

        // 停用店铺 status=0 时同步发布事件
        shopService.update(
            "MEDUSA",
            UpdateShopRequest(
                shopName = "Medusa 独立站 V2",
                salesPlatform = SalesPlatform.INDEPENDENT,
                status = 0,
                secretConfig = null,
            ),
        )
        assertEquals(3, publishedEvents.size)
        val statusEvent = publishedEvents.last() as ShopSecretConfigChanged
        assertEquals(0, statusEvent.payload.status)

        // 仅切换授权开关或回传脱敏值时保留原有密钥并发布事件
        val disabled = shopService.updateSecretConfig(
            "MEDUSA",
            ShopSecretConfig(
                authorized = false,
                secret = MedusaPlatformSecret(secretApiKey = SecretMasker.mask(rawKey), baseUrl = "http://medusa-new:9000"),
            ),
        )
        assertFalse(disabled.secretConfig.authorized)
        assertEquals(4, publishedEvents.size)
        val disableEvent = publishedEvents.last() as ShopSecretConfigChanged
        assertFalse(disableEvent.payload.secretConfig.authorized)
        val afterDisable = disableEvent.payload.secretConfig.secret as MedusaPlatformSecret
        assertEquals(rawKey, afterDisable.secretApiKey)
        assertEquals("http://medusa-new:9000", afterDisable.baseUrl)

        // 清空 secretConfig 后发布空凭证事件
        val cleared = shopService.updateSecretConfig("MEDUSA", ShopSecretConfig(authorized = false, secret = null))
        assertFalse(cleared.secretConfig.authorized)
        assertNull(cleared.secretConfig.secret)
        assertEquals(5, publishedEvents.size)
        val clearEvent = publishedEvents.last() as ShopSecretConfigChanged
        assertFalse(clearEvent.payload.secretConfig.authorized)
        assertNull(clearEvent.payload.secretConfig.secret)
    }

    @Test
    fun secretConfigValidatesPlatformMismatchAndMissingRequiredFieldsWithoutPublishing() {
        // 开启授权但未提供 secret
        val missingSecretEx = assertThrows(BusinessException::class.java) {
            shopService.create(
                CreateShopRequest(
                    shopCode = "M-1",
                    shopName = "Medusa",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    secretConfig = ShopSecretConfig(authorized = true, secret = null),
                ),
            )
        }
        assertEquals(BusinessException.SHOP_SECRET_CONFIG_INVALID, missingSecretEx.code)

        // 开启授权但缺少必填字段
        val missingKeyEx = assertThrows(BusinessException::class.java) {
            shopService.create(
                CreateShopRequest(
                    shopCode = "M-2",
                    shopName = "Medusa",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    secretConfig = ShopSecretConfig(authorized = true, secret = MedusaPlatformSecret(secretApiKey = "  ")),
                ),
            )
        }
        assertEquals(BusinessException.SHOP_SECRET_CONFIG_INVALID, missingKeyEx.code)

        // 平台与凭证类型不匹配
        val mismatchEx = assertThrows(BusinessException::class.java) {
            shopService.create(
                CreateShopRequest(
                    shopCode = "M-3",
                    shopName = "Bad Shop",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    secretConfig = ShopSecretConfig(
                        authorized = false,
                        secret = AmazonPlatformSecret(clientId = "c", clientSecret = "s", refreshToken = "r"),
                    ),
                ),
            )
        }
        assertEquals(BusinessException.SHOP_SECRET_CONFIG_INVALID, mismatchEx.code)
        assertEquals(0, publishedEvents.size)

        // 已有 Medusa 凭证时直接把平台改为 AMAZON 且未传 secretConfig 应被拒绝
        shopService.create(
            CreateShopRequest(
                shopCode = "M-4",
                shopName = "Medusa 4",
                salesPlatform = SalesPlatform.INDEPENDENT,
                secretConfig = ShopSecretConfig(authorized = true, secret = MedusaPlatformSecret(secretApiKey = "sk_123456")),
            ),
        )
        assertEquals(1, publishedEvents.size)
        val switchEx = assertThrows(BusinessException::class.java) {
            shopService.update(
                "M-4",
                UpdateShopRequest(
                    shopName = "Medusa 4",
                    salesPlatform = SalesPlatform.AMAZON,
                    status = 1,
                    secretConfig = null,
                ),
            )
        }
        assertEquals(BusinessException.SHOP_SECRET_CONFIG_INVALID, switchEx.code)
        assertEquals(1, publishedEvents.size)
    }
}
