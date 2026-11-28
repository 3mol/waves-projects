package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeGroupItemRequest
import cc.miaooo.waves.goods.dto.AttributeRequest
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.CreateAttributeGroupRequest
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.CreateGoodsRequest
import cc.miaooo.waves.goods.dto.CreateSingleSkuRequest
import cc.miaooo.waves.goods.dto.CreateSpuRequest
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
    private lateinit var skuService: SkuService
    private lateinit var spuService: SpuService
    private lateinit var service: GoodsService

    @BeforeEach
    fun setUp() {
        goodsRepository = InMemoryGoodsRepository()
        groupRepository = InMemoryAttributeGroupRepository()
        val attributeDefService = AttributeDefService(InMemoryAttributeDefRepository())
        val attributeGroupService = AttributeGroupService(groupRepository, attributeDefService)
        val categoryService = CategoryService(InMemoryCategoryRepository())
        categoryService.createCategory(CreateCategoryRequest(code = "CAT-1", name = "服装"))
        skuService = SkuService(InMemorySkuRepository(), attributeDefService, attributeGroupService)
        spuService = SpuService(InMemorySpuRepository(), categoryService, attributeDefService, attributeGroupService, skuService)
        service = GoodsService(goodsRepository, attributeDefService, attributeGroupService, skuService)

        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "COLOR", name = "颜色", valueType = AttributeValueType.ENUM, options = listOf("RED", "BLUE"))
        )
        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "MATERIAL", name = "材质", valueType = AttributeValueType.TEXT)
        )
        attributeGroupService.createAttributeGroup(
            CreateAttributeGroupRequest(
                groupCode = "G-PRODUCT",
                name = "产品属性组",
                items = listOf(AttributeGroupItemRequest("COLOR", required = true)),
            )
        )
        attributeGroupService.createAttributeGroup(
            CreateAttributeGroupRequest(
                groupCode = "G-PLATFORM",
                name = "平台属性组",
                items = listOf(AttributeGroupItemRequest("MATERIAL")),
            )
        )
        spuService.createSpu(CreateSpuRequest(spuCode = "SPU-1", name = "产品", categoryCode = "CAT-1", brand = "ACME"))
        skuService.createSingleSku(
            CreateSingleSkuRequest(
                spuCode = "SPU-1", skuCode = "SKU-1", name = "单SKU", price = BigDecimal.ONE,
                attributes = listOf(AttributeRequest("COLOR", "RED")),
            ),
            spuService,
        )
    }

    private fun createRequest(
        platformSku: String = "PLT-1",
        relatedSkuCode: String? = "SKU-1",
        productAttributes: List<AttributeRequest> = listOf(AttributeRequest("COLOR", "RED")),
        platformAttributes: List<AttributeRequest> = listOf(AttributeRequest("MATERIAL", "棉")),
    ) = CreateGoodsRequest(
        platformSku = platformSku,
        relatedSkuCode = relatedSkuCode,
        salesId = "SALE-1",
        name = "平台商品",
        salesStatus = SalesStatus.DRAFT,
        salesPlatform = "AMAZON",
        productAttributeGroupCodes = listOf("G-PRODUCT"),
        platformAttributeGroupCodes = listOf("G-PLATFORM"),
        productAttributes = productAttributes,
        platformAttributes = platformAttributes,
    )

    @Test
    @DisplayName("createGoods：平台SKU重复时被拒绝 1002")
    fun shouldRejectDuplicatePlatformSkuOnCreate() {
        service.createGoods(createRequest())

        val e = assertThrows<BusinessException> { service.createGoods(createRequest()) }
        assertEquals(BusinessException.PLATFORM_SKU_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("createGoods：关联SKU不存在时被拒绝 1004")
    fun shouldRejectUnknownRelatedSkuOnCreate() {
        val e = assertThrows<BusinessException> { service.createGoods(createRequest(relatedSkuCode = "SKU-NOPE")) }
        assertEquals(BusinessException.SKU_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("createGoods：成功创建并填充产品与平台双属性集")
    fun shouldCreateGoodsWithBothAttributeSets() {
        val response = service.createGoods(createRequest())

        assertThat(response.id).isNotNull()
        assertThat(response.platformSku).isEqualTo("PLT-1")
        assertThat(response.relatedSkuCode).isEqualTo("SKU-1")
        assertThat(response.relatedSkuName).isEqualTo("单SKU")
        assertThat(response.productAttributes.single().value).isEqualTo("RED")
        assertThat(response.platformAttributes.single().value).isEqualTo("棉")
    }

    @Test
    @DisplayName("createGoods：产品属性定义缺失时被拒绝 1010（模拟历史脏数据组）")
    fun shouldRejectGhostProductAttrDef() {
        groupRepository.save(
            cc.miaooo.waves.goods.entity.AttributeGroup().apply {
                groupCode = "G-GHOST"
                name = "脏数据组"
                items = mutableListOf(cc.miaooo.waves.goods.entity.AttributeGroupItem("NOPE", false))
            }
        )

        val e = assertThrows<BusinessException> {
            service.createGoods(createRequest().copy(productAttributeGroupCodes = listOf("G-GHOST")))
        }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("createGoods：必填属性缺失时被拒绝 1014")
    fun shouldRejectRequiredProductAttrMissing() {
        val e = assertThrows<BusinessException> {
            service.createGoods(createRequest(productAttributes = listOf(AttributeRequest("COLOR", ""))))
        }
        assertEquals(BusinessException.ATTR_REQUIRED_MISSING, e.code)
    }

    @Test
    @DisplayName("createGoods：枚举属性值非法时被拒绝 1015")
    fun shouldRejectInvalidEnumOnCreate() {
        val e = assertThrows<BusinessException> {
            service.createGoods(createRequest(productAttributes = listOf(AttributeRequest("COLOR", "GREEN"))))
        }
        assertEquals(BusinessException.ATTR_ENUM_VALUE_INVALID, e.code)
    }

    @Test
    @DisplayName("getGoodsById 与 findByPlatformSku：不存在时被拒绝 1001")
    fun shouldRejectUnknownGoodsOnGet() {
        val e1 = assertThrows<BusinessException> { service.getGoodsById(999L) }
        assertEquals(BusinessException.GOODS_NOT_FOUND, e1.code)

        val e2 = assertThrows<BusinessException> { service.findByPlatformSku("PLT-NOPE") }
        assertEquals(BusinessException.GOODS_NOT_FOUND, e2.code)
    }

    @Test
    @DisplayName("listGoodsBySkuCode：返回关联该 SKU 的商品，listGoods 分页")
    fun shouldListBySkuCodeAndPaged() {
        service.createGoods(createRequest(platformSku = "PLT-1"))
        service.createGoods(createRequest(platformSku = "PLT-2"))

        val ofSku = service.listGoodsBySkuCode("SKU-1")
        assertThat(ofSku.map { it.platformSku }).containsExactlyInAnyOrder("PLT-1", "PLT-2")

        val page = service.listGoods(PageRequest.of(0, 10))
        assertThat(page.total).isEqualTo(2)
    }

    @Test
    @DisplayName("listOnSale：只返回在售商品")
    fun shouldListOnlyOnSale() {
        val created = service.createGoods(createRequest())
        service.updateStatus(created.id!!, SalesStatus.ON_SALE)
        service.createGoods(createRequest(platformSku = "PLT-2"))

        val onSale = service.listOnSale()

        assertThat(onSale.map { it.platformSku }).containsExactly("PLT-1")
    }

    @Test
    @DisplayName("updateStatus：上架未关联SKU时被拒绝 1018")
    fun shouldRejectOnSaleWithoutRelatedSku() {
        val created = service.createGoods(createRequest(relatedSkuCode = null))

        val e = assertThrows<BusinessException> { service.updateStatus(created.id!!, SalesStatus.ON_SALE) }
        assertEquals(BusinessException.GOODS_ON_SALE_REQUIRES_SKU, e.code)
    }

    @Test
    @DisplayName("updateStatus：商品不存在时被拒绝 1001")
    fun shouldRejectUpdateStatusUnknownGoods() {
        val e = assertThrows<BusinessException> { service.updateStatus(999L, SalesStatus.OFF_SALE) }
        assertEquals(BusinessException.GOODS_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateStatus：已关联SKU时上架成功且支持上下架往返")
    fun shouldUpdateStatusWithRelatedSku() {
        val created = service.createGoods(createRequest())

        val onSale = service.updateStatus(created.id!!, SalesStatus.ON_SALE)
        assertThat(onSale.salesStatus).isEqualTo(SalesStatus.ON_SALE)

        val offSale = service.updateStatus(created.id!!, SalesStatus.OFF_SALE)
        assertThat(offSale.salesStatus).isEqualTo(SalesStatus.OFF_SALE)
    }

    @Test
    @DisplayName("linkSku：商品或SKU不存在时被拒绝 1001/1004")
    fun shouldRejectLinkSkuWithUnknownEntities() {
        val created = service.createGoods(createRequest())

        val e1 = assertThrows<BusinessException> { service.linkSku(999L, "SKU-1") }
        assertEquals(BusinessException.GOODS_NOT_FOUND, e1.code)

        val e2 = assertThrows<BusinessException> { service.linkSku(created.id!!, "SKU-NOPE") }
        assertEquals(BusinessException.SKU_NOT_FOUND, e2.code)
    }

    @Test
    @DisplayName("linkSku：成功关联并回填 SKU 名称")
    fun shouldLinkSku() {
        val created = service.createGoods(createRequest(relatedSkuCode = null))

        val response = service.linkSku(created.id!!, "SKU-1")

        assertThat(response.relatedSkuCode).isEqualTo("SKU-1")
        assertThat(response.relatedSkuName).isEqualTo("单SKU")
    }
}
