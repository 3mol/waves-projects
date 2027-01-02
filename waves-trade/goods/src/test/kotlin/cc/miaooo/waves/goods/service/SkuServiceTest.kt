package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeGroupItemRequest
import cc.miaooo.waves.goods.dto.AttributeRequest
import cc.miaooo.waves.goods.dto.BundleComponentRequest
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.CreateAttributeGroupRequest
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.CreateSingleSkuRequest
import cc.miaooo.waves.goods.dto.CreateSpuRequest
import cc.miaooo.waves.goods.dto.UpdateSkuRequest
import cc.miaooo.waves.goods.entity.Sku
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
class SkuServiceTest {

    private lateinit var skuRepository: InMemorySkuRepository
    private lateinit var spuRepository: InMemorySpuRepository
    private lateinit var groupRepository: InMemoryAttributeGroupRepository
    private lateinit var attributeDefService: AttributeDefService
    private lateinit var attributeGroupService: AttributeGroupService
    private lateinit var skuService: SkuService
    private lateinit var spuService: SpuService

    @BeforeEach
    fun setUp() {
        skuRepository = InMemorySkuRepository()
        spuRepository = InMemorySpuRepository()
        groupRepository = InMemoryAttributeGroupRepository()
        attributeDefService = AttributeDefService(InMemoryAttributeDefRepository())
        attributeGroupService = AttributeGroupService(groupRepository, attributeDefService)
        val categoryService = CategoryService(InMemoryCategoryRepository())
        categoryService.createCategory(CreateCategoryRequest(code = "CAT-1", name = "服装"))
        // 组装顺序：SkuService 无环依赖在前，SpuService 持有 skuService 在后（循环依赖靠方法参数解开）
        skuService = SkuService(skuRepository, attributeDefService, attributeGroupService)
        spuService = SpuService(spuRepository, categoryService, attributeDefService, attributeGroupService, skuService)

        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "COLOR", name = "颜色", valueType = AttributeValueType.ENUM, options = listOf("RED", "BLUE"))
        )
        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "SIZE", name = "尺码", valueType = AttributeValueType.TEXT)
        )
        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "BRAND", name = "品牌", valueType = AttributeValueType.TEXT)
        )
        attributeGroupService.createAttributeGroup(
            CreateAttributeGroupRequest(
                groupCode = "G-1",
                name = "基础组",
                items = listOf(
                    AttributeGroupItemRequest("COLOR", required = true),
                    AttributeGroupItemRequest("SIZE"),
                ),
            )
        )
        spuService.createSpu(
            CreateSpuRequest(
                spuCode = "SPU-1",
                name = "基础产品",
                categoryCode = "CAT-1",
                brand = "ACME",
                attributeGroupCodes = listOf("G-1"),
            )
        )
    }

    private fun singleSkuRequest(
        skuCode: String = "SKU-1",
        spuCode: String = "SPU-1",
        attributes: List<AttributeRequest> = listOf(AttributeRequest("COLOR", "RED"), AttributeRequest("SIZE", "L")),
    ) = CreateSingleSkuRequest(
        spuCode = spuCode,
        skuCode = skuCode,
        name = "单SKU",
        price = BigDecimal("9.90"),
        attributes = attributes,
    )

    // —— createSingleSku：属性引擎 ——

    @Test
    @DisplayName("createSingleSku：成功解析属性组并填充属性三元组")
    fun shouldCreateSingleSkuWithResolvedAttributes() {
        val response = skuService.createSingleSku(singleSkuRequest(), spuService)

        assertThat(response.id).isNotNull()
        assertThat(response.skuCode).isEqualTo("SKU-1")
        assertThat(response.type.name).isEqualTo("SINGLE")
        val color = response.attributes.first { it.code == "COLOR" }
        assertThat(color.name).isEqualTo("颜色")
        assertThat(color.value).isEqualTo("RED")
        assertThat(color.valueType).isEqualTo(AttributeValueType.ENUM)
        assertThat(response.attributes.first { it.code == "SIZE" }.value).isEqualTo("L")
    }

    @Test
    @DisplayName("createSingleSku：必填属性缺失时被拒绝 1014")
    fun shouldRejectRequiredAttributeMissing() {
        val e = assertThrows<BusinessException> {
            skuService.createSingleSku(singleSkuRequest(attributes = listOf(AttributeRequest("COLOR", ""))), spuService)
        }
        assertEquals(BusinessException.ATTR_REQUIRED_MISSING, e.code)
    }

    @Test
    @DisplayName("createSingleSku：枚举属性值不在选项内时被拒绝 1015")
    fun shouldRejectInvalidEnumValue() {
        val e = assertThrows<BusinessException> {
            skuService.createSingleSku(singleSkuRequest(attributes = listOf(AttributeRequest("COLOR", "GREEN"))), spuService)
        }
        assertEquals(BusinessException.ATTR_ENUM_VALUE_INVALID, e.code)
    }

    @Test
    @DisplayName("createSingleSku：属性定义缺失时被拒绝 1010（模拟历史脏数据组）")
    fun shouldRejectWhenAttrDefMissing() {
        // 直插引用不存在定义的属性组（模拟历史脏数据——正常编排下 createAttributeGroup 已校验），
        // 并让 SPU 引用它：组存在故 resolve 通过，属性填充阶段才发现定义缺失
        groupRepository.save(
            cc.miaooo.waves.goods.entity.AttributeGroup().apply {
                groupCode = "G-GHOST"
                name = "脏数据组"
                items = mutableListOf(cc.miaooo.waves.goods.entity.AttributeGroupItem("NOPE", false))
            }
        )
        spuRepository.findBySpuCode("SPU-1")!!.attributeGroupCodes = mutableListOf("G-GHOST")

        val e = assertThrows<BusinessException> {
            skuService.createSingleSku(singleSkuRequest(), spuService)
        }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("createSingleSku：SKU编码已存在时被拒绝 1006")
    fun shouldRejectDuplicateSkuCodeOnCreate() {
        skuService.createSingleSku(singleSkuRequest(), spuService)

        val e = assertThrows<BusinessException> {
            skuService.createSingleSku(singleSkuRequest(skuCode = "SKU-1", attributes = listOf(AttributeRequest("COLOR", "BLUE"))), spuService)
        }
        assertEquals(BusinessException.SKU_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("createSingleSku：SPU不存在时被拒绝 1003")
    fun shouldRejectUnknownSpuOnCreate() {
        val e = assertThrows<BusinessException> {
            skuService.createSingleSku(singleSkuRequest(spuCode = "SPU-NOPE"), spuService)
        }
        assertEquals(BusinessException.SPU_NOT_FOUND, e.code)
    }

    // —— createBundleSku ——

    private fun seedComponents(): List<Long> {
        val a = skuService.createSingleSku(singleSkuRequest(skuCode = "COMP-A"), spuService)
        val b = skuService.createSingleSku(singleSkuRequest(skuCode = "COMP-B"), spuService)
        return listOf(a.id!!, b.id!!)
    }

    @Test
    @DisplayName("createBundleSku：成功创建并回填组件编码与名称")
    fun shouldCreateBundleSku() {
        val ids = seedComponents()

        val response = skuService.createBundleSku(
            cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                spuCode = "SPU-1",
                skuCode = "BUNDLE-1",
                name = "组合装",
                price = BigDecimal("19.90"),
                components = listOf(BundleComponentRequest(ids[0], 2), BundleComponentRequest(ids[1], 1)),
            ),
            spuService,
        )

        assertThat(response.type.name).isEqualTo("BUNDLE")
        assertThat(response.components).hasSize(2)
        assertThat(response.components!!.first { it.componentSkuId == ids[0] }.componentSkuCode).isEqualTo("COMP-A")
        assertThat(response.components!!.first { it.componentSkuId == ids[1] }.quantity).isEqualTo(1)
    }

    @Test
    @DisplayName("createBundleSku：SKU编码已存在时被拒绝 1006")
    fun shouldRejectDuplicateSkuCodeOnBundle() {
        seedComponents()

        val e = assertThrows<BusinessException> {
            skuService.createBundleSku(
                cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                    spuCode = "SPU-1", skuCode = "COMP-A", name = "x",
                    price = BigDecimal.ONE, components = listOf(BundleComponentRequest(1L, 1)),
                ),
                spuService,
            )
        }
        assertEquals(BusinessException.SKU_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("createBundleSku：SPU不存在时被拒绝 1003")
    fun shouldRejectUnknownSpuOnBundle() {
        val e = assertThrows<BusinessException> {
            skuService.createBundleSku(
                cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                    spuCode = "SPU-NOPE", skuCode = "BUNDLE-X", name = "x",
                    price = BigDecimal.ONE, components = listOf(BundleComponentRequest(1L, 1)),
                ),
                spuService,
            )
        }
        assertEquals(BusinessException.SPU_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("createBundleSku：组件重复时被拒绝 1009")
    fun shouldRejectDuplicateComponent() {
        val ids = seedComponents()

        val e = assertThrows<BusinessException> {
            skuService.createBundleSku(
                cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                    spuCode = "SPU-1", skuCode = "BUNDLE-DUP", name = "x",
                    price = BigDecimal.ONE,
                    components = listOf(BundleComponentRequest(ids[0], 1), BundleComponentRequest(ids[0], 2)),
                ),
                spuService,
            )
        }
        assertEquals(BusinessException.BUNDLE_COMPONENT_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("createBundleSku：组件SKU不存在时被拒绝 1007")
    fun shouldRejectUnknownComponent() {
        seedComponents()

        val e = assertThrows<BusinessException> {
            skuService.createBundleSku(
                cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                    spuCode = "SPU-1", skuCode = "BUNDLE-GHOST", name = "x",
                    price = BigDecimal.ONE, components = listOf(BundleComponentRequest(999L, 1)),
                ),
                spuService,
            )
        }
        assertEquals(BusinessException.BUNDLE_COMPONENT_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("createBundleSku：组件本身是组合品时拒绝嵌套 1008")
    fun shouldRejectNestedBundle() {
        val ids = seedComponents()
        skuService.createBundleSku(
            cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                spuCode = "SPU-1", skuCode = "BUNDLE-INNER", name = "内层组合",
                price = BigDecimal.ONE, components = listOf(BundleComponentRequest(ids[0], 1)),
            ),
            spuService,
        )
        val innerId = skuService.getSkuByCode("BUNDLE-INNER").id!!

        val e = assertThrows<BusinessException> {
            skuService.createBundleSku(
                cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                    spuCode = "SPU-1", skuCode = "BUNDLE-OUTER", name = "外层组合",
                    price = BigDecimal.ONE, components = listOf(BundleComponentRequest(innerId, 1)),
                ),
                spuService,
            )
        }
        assertEquals(BusinessException.BUNDLE_CANNOT_CONTAIN_BUNDLE, e.code)
    }

    // —— 查询与更新 ——

    @Test
    @DisplayName("getSkuById 与 getSkuByCode：不存在时被拒绝 1004")
    fun shouldRejectUnknownSkuOnGet() {
        val e1 = assertThrows<BusinessException> { skuService.getSkuById(999L) }
        assertEquals(BusinessException.SKU_NOT_FOUND, e1.code)

        val e2 = assertThrows<BusinessException> { skuService.getSkuByCode("SKU-NOPE") }
        assertEquals(BusinessException.SKU_NOT_FOUND, e2.code)
    }

    @Test
    @DisplayName("listSkus 分页返回全部，listSkusBySpuCode 只返回该 SPU 的 SKU")
    fun shouldListSkus() {
        skuService.createSingleSku(singleSkuRequest(skuCode = "SKU-1"), spuService)
        skuService.createSingleSku(singleSkuRequest(skuCode = "SKU-2"), spuService)

        val page = skuService.listSkus(PageRequest.of(0, 10))
        assertThat(page.total).isEqualTo(2)

        spuService.createSpu(CreateSpuRequest(spuCode = "SPU-2", name = "产品二", categoryCode = "CAT-1", brand = "ACME"))
        skuService.createSingleSku(singleSkuRequest(skuCode = "SKU-3", spuCode = "SPU-2"), spuService)

        val ofSpu1 = skuService.listSkusBySpuCode("SPU-1")
        assertThat(ofSpu1.map { it.skuCode }).containsExactlyInAnyOrder("SKU-1", "SKU-2")

        val detailsOfSpu1 = skuService.listSkuDetailsBySpuCode("SPU-1")
        assertThat(detailsOfSpu1).hasSize(2)
        assertThat(detailsOfSpu1.first { it.skuCode == "SKU-1" }.attributes)
            .extracting<String> { it.code }
            .containsExactly("COLOR", "SIZE")
    }

    @Test
    @DisplayName("updatePrice：成功更新价格")
    fun shouldUpdatePrice() {
        val created = skuService.createSingleSku(singleSkuRequest(), spuService)

        val response = skuService.updatePrice(created.id!!, BigDecimal("19.90"))

        assertThat(response.price).isEqualByComparingTo(BigDecimal("19.90"))
    }

    @Test
    @DisplayName("updateSkuByCode：SKU不存在时被拒绝 1004")
    fun shouldRejectUpdateUnknownSku() {
        val e = assertThrows<BusinessException> {
            skuService.updateSkuByCode(
                "SKU-NOPE",
                UpdateSkuRequest(name = "x", price = BigDecimal.ONE),
                spuService,
            )
        }
        assertEquals(BusinessException.SKU_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateSkuByCode：SKU关联的SPU已被删除时被拒绝 1003（模拟孤儿数据）")
    fun shouldRejectUpdateOrphanSku() {
        // 直插孤儿 SKU（spuCode 指向不存在的 SPU，模拟历史脏数据）
        skuRepository.save(
            Sku().apply {
                spuCode = "SPU-GHOST"
                skuCode = "SKU-ORPHAN"
                name = "孤儿"
                price = BigDecimal.ONE
            }
        )

        val e = assertThrows<BusinessException> {
            skuService.updateSkuByCode(
                "SKU-ORPHAN",
                UpdateSkuRequest(name = "x", price = BigDecimal.ONE),
                spuService,
            )
        }
        assertEquals(BusinessException.SPU_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateSkuByCode：成功更新并按属性组重算属性")
    fun shouldUpdateAndRecalculateAttributes() {
        skuService.createSingleSku(singleSkuRequest(), spuService)

        val response = skuService.updateSkuByCode(
            "SKU-1",
            UpdateSkuRequest(
                name = "改名SKU",
                price = BigDecimal("29.90"),
                attributes = listOf(AttributeRequest("COLOR", "BLUE"), AttributeRequest("SIZE", "M")),
            ),
            spuService,
        )

        assertThat(response.name).isEqualTo("改名SKU")
        assertThat(response.price).isEqualByComparingTo(BigDecimal("29.90"))
        assertThat(response.attributes.first { it.code == "COLOR" }.value).isEqualTo("BLUE")
        assertThat(response.attributes.first { it.code == "SIZE" }.value).isEqualTo("M")
    }

    @Test
    @DisplayName("updateSkuByCode：必填属性缺失时被拒绝 1014")
    fun shouldRejectUpdateWithMissingRequired() {
        skuService.createSingleSku(singleSkuRequest(), spuService)

        val e = assertThrows<BusinessException> {
            skuService.updateSkuByCode(
                "SKU-1",
                UpdateSkuRequest(name = "x", price = BigDecimal.ONE, attributes = listOf(AttributeRequest("COLOR", ""))),
                spuService,
            )
        }
        assertEquals(BusinessException.ATTR_REQUIRED_MISSING, e.code)
    }

    @Test
    @DisplayName("SKU 支持多图：单品创建/更新、组合创建与 listSkusBySpuCode 均返回 images")
    fun shouldPersistAndReturnImagesForSingleAndBundleSkus() {
        val single = skuService.createSingleSku(
            CreateSingleSkuRequest(
                spuCode = "SPU-1",
                skuCode = "SKU-IMG-1",
                name = "多图单品",
                price = BigDecimal("19.90"),
                attributes = listOf(AttributeRequest("COLOR", "RED"), AttributeRequest("SIZE", "M")),
                images = " https://cdn.example/1.png,https://cdn.example/2.png ",
            ),
            spuService,
        )
        assertThat(single.images).isEqualTo("https://cdn.example/1.png,https://cdn.example/2.png")

        val updated = skuService.updateSkuByCode(
            "SKU-IMG-1",
            UpdateSkuRequest(
                name = "多图单品-更新",
                price = BigDecimal("21.00"),
                attributes = listOf(AttributeRequest("COLOR", "BLUE"), AttributeRequest("SIZE", "L")),
                images = "https://cdn.example/3.png,https://cdn.example/4.png",
            ),
            spuService,
        )
        assertThat(updated.images).isEqualTo("https://cdn.example/3.png,https://cdn.example/4.png")

        val bundle = skuService.createBundleSku(
            cc.miaooo.waves.goods.dto.CreateBundleSkuRequest(
                spuCode = "SPU-1",
                skuCode = "SKU-BDL-IMG",
                name = "多图组合",
                price = BigDecimal("39.00"),
                components = listOf(BundleComponentRequest(single.id!!, 2)),
                images = " https://cdn.example/b1.png,https://cdn.example/b2.png ",
            ),
            spuService,
        )
        assertThat(bundle.images).isEqualTo("https://cdn.example/b1.png,https://cdn.example/b2.png")

        val summaries = skuService.listSkusBySpuCode("SPU-1").associateBy { it.skuCode }
        assertThat(summaries["SKU-IMG-1"]?.images).isEqualTo("https://cdn.example/3.png,https://cdn.example/4.png")
        assertThat(summaries["SKU-BDL-IMG"]?.images).isEqualTo("https://cdn.example/b1.png,https://cdn.example/b2.png")
    }
}
