package cc.miaooo.waves.goods.service

import cc.miaooo.waves.base.client.dto.ShopClientResponse
import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.enum.GoodsListingChangeType
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeGroupItemRequest
import cc.miaooo.waves.goods.dto.AttributeRequest
import cc.miaooo.waves.goods.dto.BindShopRequest
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.CreateAttributeGroupRequest
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.CreateGoodsRequest
import cc.miaooo.waves.goods.dto.CreateSingleSkuRequest
import cc.miaooo.waves.goods.dto.CreateSpuRequest
import cc.miaooo.waves.goods.entity.AttributeGroup
import cc.miaooo.waves.goods.entity.AttributeGroupItem
import cc.miaooo.waves.goods.repository.InMemoryAttributeDefRepository
import cc.miaooo.waves.goods.repository.InMemoryAttributeGroupRepository
import cc.miaooo.waves.goods.repository.InMemoryCategoryRepository
import cc.miaooo.waves.goods.repository.InMemoryGoodsRepository
import cc.miaooo.waves.goods.repository.InMemorySkuRepository
import cc.miaooo.waves.goods.repository.InMemorySpuRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@Tag("goods")
class GoodsServiceTest {

    private lateinit var goodsRepository: InMemoryGoodsRepository
    private lateinit var groupRepository: InMemoryAttributeGroupRepository
    private lateinit var attributeDefService: AttributeDefService
    private lateinit var attributeGroupService: AttributeGroupService
    private lateinit var skuService: SkuService
    private lateinit var spuService: SpuService
    private lateinit var service: GoodsService
    private lateinit var publishedEvents: MutableList<GoodsListingChanged>

    private val stubShops = mutableMapOf(
        "AMZ-US-1" to ShopClientResponse(1L, "AMZ-US-1", "Amazon US 1", SalesPlatform.AMAZON, "US", 1),
        "AMZ-US-2" to ShopClientResponse(2L, "AMZ-US-2", "Amazon US 2", SalesPlatform.AMAZON, "US", 1),
        "WAVESSHOP" to ShopClientResponse(3L, "WAVESSHOP", "WavesShop", SalesPlatform.INDEPENDENT, null, 1),
    )

    @BeforeEach
    fun setUp() {
        goodsRepository = InMemoryGoodsRepository()
        groupRepository = InMemoryAttributeGroupRepository()
        attributeDefService = AttributeDefService(InMemoryAttributeDefRepository())
        attributeGroupService = AttributeGroupService(groupRepository, attributeDefService)
        val categoryService = CategoryService(InMemoryCategoryRepository())
        categoryService.createCategory(CreateCategoryRequest(code = "CAT-1", name = "服装"))
        skuService = SkuService(InMemorySkuRepository(), attributeDefService, attributeGroupService)
        spuService = SpuService(InMemorySpuRepository(), categoryService, attributeDefService, attributeGroupService, skuService)
        publishedEvents = mutableListOf()

        val validator = object : GoodsBaseShopValidator {
            override fun resolveShop(shopCode: String): ShopClientResponse? = stubShops[shopCode]
        }
        val publisher = object : EventPublisher {
            override val isTransactional: Boolean = true
            override fun publish(event: DomainEvent<*, *>) {
                if (event is GoodsListingChanged) publishedEvents.add(event)
            }
        }
        service = GoodsService(
            goodsRepository,
            attributeDefService,
            attributeGroupService,
            skuService,
            validator,
            publisher,
        )

        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "COLOR", name = "颜色", valueType = AttributeValueType.ENUM, options = listOf("RED", "BLUE")),
        )
        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "MATERIAL", name = "材质", valueType = AttributeValueType.TEXT),
        )
        attributeGroupService.createAttributeGroup(
            CreateAttributeGroupRequest(
                groupCode = "G-PRODUCT",
                name = "产品属性组",
                items = listOf(AttributeGroupItemRequest("COLOR", required = true)),
            ),
        )
        attributeGroupService.createAttributeGroup(
            CreateAttributeGroupRequest(
                groupCode = "G-PLATFORM",
                name = "平台属性组",
                items = listOf(AttributeGroupItemRequest("MATERIAL")),
            ),
        )
        spuService.createSpu(CreateSpuRequest(spuCode = "SPU-1", name = "产品", categoryCode = "CAT-1", brand = "ACME"))
        skuService.createSingleSku(
            CreateSingleSkuRequest(
                spuCode = "SPU-1",
                skuCode = "SKU-1",
                name = "单SKU",
                price = BigDecimal.ONE,
                attributes = listOf(AttributeRequest("COLOR", "RED")),
            ),
            spuService,
        )
        skuService.createSingleSku(
            CreateSingleSkuRequest(
                spuCode = "SPU-1",
                skuCode = "SKU-2",
                name = "单SKU-2",
                price = BigDecimal.TEN,
                attributes = listOf(AttributeRequest("COLOR", "BLUE")),
            ),
            spuService,
        )
    }

    private fun createRequest(
        shopCode: String = "amz-us-1",
        platformSku: String = "PLT-1",
        relatedSkuCode: String? = "SKU-1",
        salesStatus: SalesStatus = SalesStatus.DRAFT,
        salesPlatform: String = "AMAZON",
        productAttributes: List<AttributeRequest> = listOf(AttributeRequest("COLOR", "RED")),
        platformAttributes: List<AttributeRequest> = listOf(AttributeRequest("MATERIAL", "棉")),
    ) = CreateGoodsRequest(
        shopCode = shopCode,
        platformSku = platformSku,
        relatedSkuCode = relatedSkuCode,
        salesId = "SALE-1",
        name = "平台商品",
        salesStatus = salesStatus,
        salesPlatform = salesPlatform,
        productAttributeGroupCodes = listOf("G-PRODUCT"),
        platformAttributeGroupCodes = listOf("G-PLATFORM"),
        productAttributes = productAttributes,
        platformAttributes = platformAttributes,
    )

    @Test
    @DisplayName("createGoods：同店铺平台SKU重复时拒绝 1002，不同店铺允许同名 platformSku")
    fun shouldAllowSamePlatformSkuAcrossDifferentShopsButRejectWithinSameShop() {
        val g1 = service.createGoods(createRequest(shopCode = "amz-us-1", platformSku = "PLT-1"))
        val g2 = service.createGoods(createRequest(shopCode = "amz-us-2", platformSku = "PLT-1"))

        assertThat(g1.shopCode).isEqualTo("AMZ-US-1")
        assertThat(g2.shopCode).isEqualTo("AMZ-US-2")

        val dup = assertThrows<BusinessException> {
            service.createGoods(createRequest(shopCode = "AMZ-US-1", platformSku = "PLT-1"))
        }
        assertEquals(BusinessException.PLATFORM_SKU_DUPLICATE, dup.code)

        // findByPlatformSku 遇到多店重名时抛 1021，按店铺精确查正常返回
        val ambiguous = assertThrows<BusinessException> { service.findByPlatformSku("PLT-1") }
        assertEquals(BusinessException.GOODS_PLATFORM_SKU_AMBIGUOUS, ambiguous.code)

        assertThat(service.findByShopAndPlatformSku("amz-us-2", "PLT-1").id).isEqualTo(g2.id)
    }

    @Test
    @DisplayName("createGoods：留空 salesPlatform 自动取店铺平台，平台不一致抛 1020")
    fun shouldAutoResolveOrValidateSalesPlatformAgainstShop() {
        val created = service.createGoods(createRequest(shopCode = "wavesshop", salesPlatform = ""))
        assertThat(created.shopCode).isEqualTo("WAVESSHOP")
        assertThat(created.salesPlatform).isEqualTo("INDEPENDENT")

        val mismatch = assertThrows<BusinessException> {
            service.createGoods(createRequest(shopCode = "AMZ-US-1", salesPlatform = "INDEPENDENT"))
        }
        assertEquals(BusinessException.GOODS_SHOP_PLATFORM_MISMATCH, mismatch.code)

        // 未启用远端校验时未指定 platform 抛 1020
        val noOpService = GoodsService(goodsRepository, attributeDefService, attributeGroupService, skuService)
        val missingPlatform = assertThrows<BusinessException> {
            noOpService.createGoods(createRequest(shopCode = "CUSTOM", platformSku = "PLT-X", salesPlatform = ""))
        }
        assertEquals(BusinessException.GOODS_SHOP_PLATFORM_MISMATCH, missingPlatform.code)
    }

    @Test
    @DisplayName("createGoods：关联SKU不存在时拒绝 1004，直接 ON_SALE 无关联SKU拒绝 1018")
    fun shouldRejectUnknownRelatedSkuAndOnSaleWithoutSku() {
        val e1 = assertThrows<BusinessException> { service.createGoods(createRequest(relatedSkuCode = "SKU-NOPE")) }
        assertEquals(BusinessException.SKU_NOT_FOUND, e1.code)

        val e2 = assertThrows<BusinessException> {
            service.createGoods(createRequest(relatedSkuCode = null, salesStatus = SalesStatus.ON_SALE))
        }
        assertEquals(BusinessException.GOODS_ON_SALE_REQUIRES_SKU, e2.code)
    }

    @Test
    @DisplayName("createGoods：成功创建并填充产品与平台双属性集，同时发布 CREATED 事件")
    fun shouldCreateGoodsWithBothAttributeSets() {
        val response = service.createGoods(createRequest())

        assertThat(response.id).isNotNull()
        assertThat(response.shopCode).isEqualTo("AMZ-US-1")
        assertThat(response.platformSku).isEqualTo("PLT-1")
        assertThat(response.relatedSkuCode).isEqualTo("SKU-1")
        assertThat(response.relatedSkuName).isEqualTo("单SKU")
        assertThat(response.productAttributes.single().value).isEqualTo("RED")
        assertThat(response.platformAttributes.single().value).isEqualTo("棉")
        assertThat(publishedEvents).hasSize(1)
        assertThat(publishedEvents.single().aggregateId).isEqualTo("SKU-1")
        assertThat(publishedEvents.single().payload.changeType).isEqualTo(GoodsListingChangeType.CREATED)
    }

    @Test
    @DisplayName("createGoods：属性定义缺失 1010 / 必填缺失 1014 / 枚举非法 1015")
    fun shouldValidateAttributesOnCreate() {
        groupRepository.save(
            AttributeGroup().apply {
                groupCode = "G-GHOST"
                name = "脏数据组"
                items = mutableListOf(AttributeGroupItem("NOPE", false))
            },
        )

        val eGhost = assertThrows<BusinessException> {
            service.createGoods(createRequest().copy(productAttributeGroupCodes = listOf("G-GHOST")))
        }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, eGhost.code)

        val eReq = assertThrows<BusinessException> {
            service.createGoods(createRequest(productAttributes = listOf(AttributeRequest("COLOR", ""))))
        }
        assertEquals(BusinessException.ATTR_REQUIRED_MISSING, eReq.code)

        val eEnum = assertThrows<BusinessException> {
            service.createGoods(createRequest(productAttributes = listOf(AttributeRequest("COLOR", "GREEN"))))
        }
        assertEquals(BusinessException.ATTR_ENUM_VALUE_INVALID, eEnum.code)
    }

    @Test
    @DisplayName("查询方法：getGoodsById / findByPlatformSku / listGoods筛选 / listGoodsByShop / listOnSale")
    fun shouldQueryAndFilterGoods() {
        assertEquals(BusinessException.GOODS_NOT_FOUND, assertThrows<BusinessException> { service.getGoodsById(999L) }.code)
        assertEquals(BusinessException.GOODS_NOT_FOUND, assertThrows<BusinessException> { service.findByPlatformSku("PLT-NOPE") }.code)
        assertEquals(
            BusinessException.GOODS_NOT_FOUND,
            assertThrows<BusinessException> { service.findByShopAndPlatformSku("AMZ-US-1", "PLT-NOPE") }.code,
        )

        val g1 = service.createGoods(createRequest(shopCode = "AMZ-US-1", platformSku = "PLT-1", salesStatus = SalesStatus.ON_SALE))
        service.createGoods(createRequest(shopCode = "AMZ-US-2", platformSku = "PLT-2", salesStatus = SalesStatus.DRAFT))
        service.createGoods(createRequest(shopCode = "WAVESSHOP", platformSku = "PLT-3", salesPlatform = "INDEPENDENT"))

        assertThat(service.findByPlatformSku("PLT-1").id).isEqualTo(g1.id)
        assertThat(service.listGoodsBySkuCode("SKU-1").map { it.platformSku }).containsExactlyInAnyOrder("PLT-1", "PLT-2", "PLT-3")
        assertThat(service.listOnSale().map { it.platformSku }).containsExactly("PLT-1")
        assertThat(service.listGoodsByShop("amz-us-1", SalesStatus.ON_SALE).map { it.platformSku }).containsExactly("PLT-1")
        assertThat(service.listGoodsByShop("amz-us-1", SalesStatus.OFF_SALE)).isEmpty()

        val filtered = service.listGoods(PageRequest.of(0, 10), shopCode = "amz-us-2", salesPlatform = "amazon", salesStatus = SalesStatus.DRAFT)
        assertThat(filtered.total).isEqualTo(1)
        assertThat(filtered.content.single().platformSku).isEqualTo("PLT-2")
    }

    @Test
    @DisplayName("updateStatus / linkSku / bindShop：状态校验与领域事件（含换绑双事件）")
    fun shouldPublishEventsOnStatusLinkAndBindShop() {
        val draft = service.createGoods(createRequest(relatedSkuCode = null))
        assertThat(publishedEvents).isEmpty() // DRAFT 且无 SKU 不发 CREATED

        assertEquals(
            BusinessException.GOODS_ON_SALE_REQUIRES_SKU,
            assertThrows<BusinessException> { service.updateStatus(draft.id!!, SalesStatus.ON_SALE) }.code,
        )

        val linked = service.linkSku(draft.id!!, "SKU-1")
        assertThat(linked.relatedSkuCode).isEqualTo("SKU-1")
        assertThat(publishedEvents.last().payload.changeType).isEqualTo(GoodsListingChangeType.SKU_LINKED)

        // 换绑 SKU-1 -> SKU-2 触发两条（新旧 SKU 各一条）
        publishedEvents.clear()
        service.linkSku(draft.id!!, "SKU-2")
        assertThat(publishedEvents.map { it.aggregateId }).containsExactlyInAnyOrder("SKU-2", "SKU-1")

        // 上架与下架均触发 STATUS_CHANGED
        publishedEvents.clear()
        service.updateStatus(draft.id!!, SalesStatus.ON_SALE)
        service.updateStatus(draft.id!!, SalesStatus.OFF_SALE)
        assertThat(publishedEvents).hasSize(2)
        assertThat(publishedEvents.all { it.payload.changeType == GoodsListingChangeType.STATUS_CHANGED }).isTrue()

        // bindShop 同店铺幂等不发事件；跨店正常切换发 SHOP_BOUND；平台不匹配 1020；目标冲突 1002
        publishedEvents.clear()
        service.bindShop(draft.id!!, BindShopRequest("AMZ-US-1"))
        assertThat(publishedEvents).isEmpty()

        val rebound = service.bindShop(draft.id!!, BindShopRequest("amz-us-2"))
        assertThat(rebound.shopCode).isEqualTo("AMZ-US-2")
        assertThat(publishedEvents.single().payload.changeType).isEqualTo(GoodsListingChangeType.SHOP_BOUND)

        val mismatchBind = assertThrows<BusinessException> {
            service.bindShop(draft.id!!, BindShopRequest("WAVESSHOP"))
        }
        assertEquals(BusinessException.GOODS_SHOP_PLATFORM_MISMATCH, mismatchBind.code)

        service.createGoods(createRequest(shopCode = "AMZ-US-1", platformSku = "PLT-1"))
        val conflictBind = assertThrows<BusinessException> {
            service.bindShop(draft.id!!, BindShopRequest("AMZ-US-1"))
        }
        assertEquals(BusinessException.PLATFORM_SKU_DUPLICATE, conflictBind.code)
    }

    @Test
    @DisplayName("非事务 EventPublisher 失败兜底不阻断业务写入")
    fun shouldSwallowNonTransactionalPublisherErrors() {
        val failingPublisher = object : EventPublisher {
            override val isTransactional: Boolean = false
            override fun publish(event: DomainEvent<*, *>) {
                throw IllegalStateException("kafka down")
            }
        }
        val localService = GoodsService(
            goodsRepository,
            attributeDefService,
            attributeGroupService,
            skuService,
            NoOpGoodsBaseShopValidator,
            failingPublisher,
        )
        val created = localService.createGoods(createRequest(shopCode = "AMZ-US-1", platformSku = "PLT-RESILIENT"))
        assertThat(created.platformSku).isEqualTo("PLT-RESILIENT")
    }
}
