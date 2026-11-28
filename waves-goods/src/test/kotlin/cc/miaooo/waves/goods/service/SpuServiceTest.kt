package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeGroupItemRequest
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.CreateAttributeGroupRequest
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.CreateSingleSkuRequest
import cc.miaooo.waves.goods.dto.CreateSpuRequest
import cc.miaooo.waves.goods.dto.AttributeRequest
import cc.miaooo.waves.goods.dto.UpdateSpuRequest
import cc.miaooo.waves.goods.repository.InMemoryAttributeDefRepository
import cc.miaooo.waves.goods.repository.InMemoryAttributeGroupRepository
import cc.miaooo.waves.goods.repository.InMemoryCategoryRepository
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
class SpuServiceTest {

    private lateinit var spuRepository: InMemorySpuRepository
    private lateinit var groupRepository: InMemoryAttributeGroupRepository
    private lateinit var categoryService: CategoryService
    private lateinit var skuService: SkuService
    private lateinit var spuService: SpuService

    @BeforeEach
    fun setUp() {
        spuRepository = InMemorySpuRepository()
        groupRepository = InMemoryAttributeGroupRepository()
        val attributeDefService = AttributeDefService(InMemoryAttributeDefRepository())
        val attributeGroupService = AttributeGroupService(groupRepository, attributeDefService)
        categoryService = CategoryService(InMemoryCategoryRepository())
        skuService = SkuService(InMemorySkuRepository(), attributeDefService, attributeGroupService)
        spuService = SpuService(spuRepository, categoryService, attributeDefService, attributeGroupService, skuService)

        categoryService.createCategory(CreateCategoryRequest(code = "CAT-1", name = "服装"))
        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "COLOR", name = "颜色", valueType = AttributeValueType.ENUM, options = listOf("RED", "BLUE"))
        )
        attributeGroupService.createAttributeGroup(
            CreateAttributeGroupRequest(
                groupCode = "G-1",
                name = "基础组",
                items = listOf(AttributeGroupItemRequest("COLOR", required = true)),
            )
        )
    }

    private fun createRequest(
        spuCode: String = "SPU-1",
        categoryCode: String = "CAT-1",
        groups: List<String> = listOf("G-1"),
    ) = CreateSpuRequest(
        spuCode = spuCode,
        name = "产品",
        categoryCode = categoryCode,
        brand = "ACME",
        attributeGroupCodes = groups,
    )

    @Test
    @DisplayName("createSpu：SPU编码重复时被拒绝 1005")
    fun shouldRejectDuplicateCodeOnCreate() {
        spuService.createSpu(createRequest())

        val e = assertThrows<BusinessException> { spuService.createSpu(createRequest()) }
        assertEquals(BusinessException.SPU_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("createSpu：分类不存在时被拒绝 1016")
    fun shouldRejectUnknownCategoryOnCreate() {
        val e = assertThrows<BusinessException> { spuService.createSpu(createRequest(categoryCode = "CAT-NOPE")) }
        assertEquals(BusinessException.CATEGORY_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("createSpu：成功保存并解析属性组")
    fun shouldCreateSpu() {
        val response = spuService.createSpu(createRequest())

        assertThat(response.id).isNotNull()
        assertThat(response.spuCode).isEqualTo("SPU-1")
        assertThat(response.categoryName).isEqualTo("服装")
        assertThat(response.resolvedAttributes).hasSize(1)
        assertThat(response.resolvedAttributes.single().code).isEqualTo("COLOR")
        assertThat(response.resolvedAttributes.single().required).isTrue()
    }

    @Test
    @DisplayName("updateSpuByCode：SPU不存在时被拒绝 1003")
    fun shouldRejectUpdateUnknownSpu() {
        val e = assertThrows<BusinessException> {
            spuService.updateSpuByCode("SPU-NOPE", createRequest().let { UpdateSpuRequest(it.name, it.description, it.categoryCode, it.brand) })
        }
        assertEquals(BusinessException.SPU_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateSpuByCode：分类不存在时被拒绝 1016")
    fun shouldRejectUpdateWithUnknownCategory() {
        spuService.createSpu(createRequest())

        val e = assertThrows<BusinessException> {
            spuService.updateSpuByCode("SPU-1", UpdateSpuRequest(name = "改名", categoryCode = "CAT-NOPE", brand = "ACME"))
        }
        assertEquals(BusinessException.CATEGORY_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateSpuByCode：成功更新名称与属性组")
    fun shouldUpdateSpu() {
        spuService.createSpu(createRequest())

        val response = spuService.updateSpuByCode(
            "SPU-1",
            UpdateSpuRequest(name = "改名产品", categoryCode = "CAT-1", brand = "NEW-BRAND", attributeGroupCodes = listOf()),
        )

        assertThat(response.name).isEqualTo("改名产品")
        assertThat(response.brand).isEqualTo("NEW-BRAND")
        assertThat(response.resolvedAttributes).isEmpty()
    }

    @Test
    @DisplayName("getSpuById 与 getSpuByCode：不存在时被拒绝 1003")
    fun shouldRejectUnknownSpuOnGet() {
        val e1 = assertThrows<BusinessException> { spuService.getSpuById(999L) }
        assertEquals(BusinessException.SPU_NOT_FOUND, e1.code)

        val e2 = assertThrows<BusinessException> { spuService.getSpuByCode("SPU-NOPE") }
        assertEquals(BusinessException.SPU_NOT_FOUND, e2.code)
    }

    @Test
    @DisplayName("listSpus：分页返回 SPU")
    fun shouldListPaged() {
        spuService.createSpu(createRequest(spuCode = "SPU-1"))
        spuService.createSpu(createRequest(spuCode = "SPU-2"))

        val page = spuService.listSpus(PageRequest.of(0, 10))

        assertThat(page.total).isEqualTo(2)
        assertThat(page.content.map { it.spuCode }).containsExactlyInAnyOrder("SPU-1", "SPU-2")
    }

    @Test
    @DisplayName("exactOption：空白编码返回 null")
    fun shouldReturnNullForBlankExactOption() {
        assertThat(spuService.exactOption("")).isNull()
        assertThat(spuService.exactOption("   ")).isNull()
    }

    @Test
    @DisplayName("existenceOptions：空列表返回空，混合值等长同序回填")
    fun shouldReturnExistenceOptions() {
        assertThat(spuService.existenceOptions(emptyList())).isEmpty()

        spuService.createSpu(createRequest(spuCode = "SPU-1"))

        val result = spuService.existenceOptions(listOf("SPU-1", "SPU-NOPE", ""))
        assertThat(result).hasSize(3)
        assertThat(result[0].exists).isTrue()
        assertThat(result[0].name).isEqualTo("产品")
        assertThat(result[1].exists).isFalse()
        assertThat(result[1].name).isNull()
        assertThat(result[2].exists).isFalse()
    }

    @Test
    @DisplayName("updateStatus：成功更新状态")
    fun shouldUpdateStatus() {
        val created = spuService.createSpu(createRequest())

        val response = spuService.updateStatus(created.id!!, 0)

        assertThat(response.status).isEqualTo(0)
    }

    @Test
    @DisplayName("resolveAttributes：属性定义缺失时被拒绝 1010（模拟历史脏数据组）")
    fun shouldRejectResolveWithGhostDef() {
        groupRepository.save(
            cc.miaooo.waves.goods.entity.AttributeGroup().apply {
                groupCode = "G-GHOST"
                name = "脏数据组"
                items = mutableListOf(cc.miaooo.waves.goods.entity.AttributeGroupItem("NOPE", false))
            }
        )
        val spu = spuRepository.findBySpuCode(spuService.createSpu(createRequest()).spuCode)!!
        spu.attributeGroupCodes = mutableListOf("G-GHOST")

        val e = assertThrows<BusinessException> { spuService.resolveAttributes(spu) }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("getSpuByCode：分类缺失时分类名回退空串（模拟历史脏数据）")
    fun shouldFallbackCategoryNameWhenMissing() {
        // 直插引用不存在分类的 SPU（正常编排下 createSpu 已校验分类存在）
        val saved = spuRepository.save(
            cc.miaooo.waves.goods.entity.Spu().apply {
                spuCode = "SPU-GHOST"
                name = "孤儿产品"
                categoryCode = "CAT-NOPE"
                brand = "ACME"
            }
        )
        assertThat(saved).isNotNull

        val response = spuService.getSpuByCode("SPU-GHOST")

        assertThat(response.categoryCode).isEqualTo("CAT-NOPE")
        assertThat(response.categoryName).isEmpty()
    }

    @Test
    @DisplayName("getSpuById：详情携带该 SPU 的全部 SKU")
    fun shouldReturnDetailWithSkus() {
        val created = spuService.createSpu(createRequest())
        skuService.createSingleSku(
            CreateSingleSkuRequest(
                spuCode = "SPU-1", skuCode = "SKU-1", name = "款一", price = BigDecimal.ONE,
                attributes = listOf(AttributeRequest("COLOR", "RED")),
            ),
            spuService,
        )
        skuService.createSingleSku(
            CreateSingleSkuRequest(
                spuCode = "SPU-1", skuCode = "SKU-2", name = "款二", price = BigDecimal.TEN,
                attributes = listOf(AttributeRequest("COLOR", "BLUE")),
            ),
            spuService,
        )

        val detail = spuService.getSpuById(created.id!!)

        assertThat(detail.spuCode).isEqualTo("SPU-1")
        assertThat(detail.skus.map { it.skuCode }).containsExactlyInAnyOrder("SKU-1", "SKU-2")
    }
}
