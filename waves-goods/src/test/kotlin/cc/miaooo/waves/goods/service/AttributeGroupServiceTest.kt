package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeGroupItemRequest
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.CreateAttributeGroupRequest
import cc.miaooo.waves.goods.dto.UpdateAttributeGroupRequest
import cc.miaooo.waves.goods.repository.InMemoryAttributeDefRepository
import cc.miaooo.waves.goods.repository.InMemoryAttributeGroupRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageRequest

@Tag("goods")
class AttributeGroupServiceTest {

    private lateinit var groupRepository: InMemoryAttributeGroupRepository
    private lateinit var attributeDefService: AttributeDefService
    private lateinit var service: AttributeGroupService

    @BeforeEach
    fun setUp() {
        groupRepository = InMemoryAttributeGroupRepository()
        attributeDefService = AttributeDefService(InMemoryAttributeDefRepository())
        service = AttributeGroupService(groupRepository, attributeDefService)

        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "COLOR", name = "颜色", valueType = AttributeValueType.ENUM, options = listOf("RED", "BLUE"))
        )
        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "SIZE", name = "尺码", valueType = AttributeValueType.TEXT)
        )
        attributeDefService.createAttributeDef(
            CreateAttributeDefRequest(code = "BRAND", name = "品牌", valueType = AttributeValueType.TEXT)
        )
    }

    private fun item(attributeCode: String, required: Boolean = false) =
        AttributeGroupItemRequest(attributeCode = attributeCode, required = required)

    @Test
    @DisplayName("create：属性组编码重复时被拒绝 1013")
    fun shouldRejectDuplicateGroupCodeOnCreate() {
        service.createAttributeGroup(CreateAttributeGroupRequest(groupCode = "G-1", name = "基础组", items = listOf(item("COLOR"))))

        val e = assertThrows<BusinessException> {
            service.createAttributeGroup(CreateAttributeGroupRequest(groupCode = "G-1", name = "重复组", items = listOf(item("SIZE"))))
        }
        assertEquals(BusinessException.ATTR_GROUP_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：引用不存在的属性定义时被拒绝 1010")
    fun shouldRejectUnknownAttrDefOnCreate() {
        val e = assertThrows<BusinessException> {
            service.createAttributeGroup(
                CreateAttributeGroupRequest(groupCode = "G-1", name = "坏组", items = listOf(item("NOPE")))
            )
        }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("create：成功保存并回显条目 required 标记")
    fun shouldCreateGroup() {
        val response = service.createAttributeGroup(
            CreateAttributeGroupRequest(groupCode = "G-1", name = "基础组", items = listOf(item("COLOR", required = true), item("BRAND")))
        )

        assertThat(response.id).isNotNull()
        assertThat(response.groupCode).isEqualTo("G-1")
        assertThat(response.items).hasSize(2)
        assertThat(response.items.first { it.attributeCode == "COLOR" }.required).isTrue()
        assertThat(response.items.first { it.attributeCode == "COLOR" }.attributeName).isEqualTo("颜色")
        assertThat(response.items.first { it.attributeCode == "BRAND" }.required).isFalse()
    }

    @Test
    @DisplayName("getAttributeGroupById：不存在时被拒绝 1012")
    fun shouldRejectUnknownIdOnGet() {
        val e = assertThrows<BusinessException> { service.getAttributeGroupById(999L) }
        assertEquals(BusinessException.ATTR_GROUP_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateAttributeGroupByCode：属性组不存在时被拒绝 1012")
    fun shouldRejectUpdateUnknownGroup() {
        val e = assertThrows<BusinessException> {
            service.updateAttributeGroupByCode("G-NOPE", UpdateAttributeGroupRequest(name = "新名称", items = listOf(item("COLOR"))))
        }
        assertEquals(BusinessException.ATTR_GROUP_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateAttributeGroupByCode：引用不存在的属性定义时被拒绝 1010")
    fun shouldRejectUpdateWithUnknownAttrDef() {
        service.createAttributeGroup(CreateAttributeGroupRequest(groupCode = "G-1", name = "基础组", items = listOf(item("COLOR"))))

        val e = assertThrows<BusinessException> {
            service.updateAttributeGroupByCode("G-1", UpdateAttributeGroupRequest(name = "改名", items = listOf(item("NOPE"))))
        }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateAttributeGroupByCode：成功重建条目")
    fun shouldUpdateAndRebuildItems() {
        service.createAttributeGroup(CreateAttributeGroupRequest(groupCode = "G-1", name = "基础组", items = listOf(item("COLOR"))))

        val response = service.updateAttributeGroupByCode(
            "G-1",
            UpdateAttributeGroupRequest(name = "改名组", items = listOf(item("SIZE", required = true), item("BRAND"))),
        )

        assertThat(response.name).isEqualTo("改名组")
        assertThat(response.items.map { it.attributeCode }).containsExactly("SIZE", "BRAND")
    }

    @Test
    @DisplayName("resolveAttributeCodes：属性组不存在时被拒绝 1012")
    fun shouldRejectUnknownGroupOnResolve() {
        val e = assertThrows<BusinessException> { service.resolveAttributeCodes(listOf("G-NOPE"), emptyList()) }
        assertEquals(BusinessException.ATTR_GROUP_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("resolveAttributeCodes：跨组条目按编码去重且保持先见顺序")
    fun shouldResolveAndDeduplicateAcrossGroups() {
        service.createAttributeGroup(
            CreateAttributeGroupRequest(groupCode = "G-1", name = "组一", items = listOf(item("COLOR", required = true), item("SIZE")))
        )
        service.createAttributeGroup(
            CreateAttributeGroupRequest(groupCode = "G-2", name = "组二", items = listOf(item("COLOR", required = false), item("BRAND")))
        )

        val resolved = service.resolveAttributeCodes(listOf("G-1", "G-2"), emptyList())

        // COLOR 只出现一次且保留 G-1 的 required=true；顺序为先见顺序
        assertThat(resolved.map { it.attributeCode }).containsExactly("COLOR", "SIZE", "BRAND")
        assertThat(resolved.first { it.attributeCode == "COLOR" }.required).isTrue()
    }

    @Test
    @DisplayName("resolveAttributeCodes：额外编码去重、未知编码拒绝且非必填")
    fun shouldResolveExtraCodesWithValidation() {
        service.createAttributeGroup(
            CreateAttributeGroupRequest(groupCode = "G-1", name = "组一", items = listOf(item("COLOR")))
        )

        // 额外码与组内重复不追加
        val resolved = service.resolveAttributeCodes(listOf("G-1"), listOf("COLOR", "BRAND"))
        assertThat(resolved.map { it.attributeCode }).containsExactly("COLOR", "BRAND")
        assertThat(resolved.first { it.attributeCode == "BRAND" }.required).isFalse()

        // 未知额外编码抛 1010
        val e = assertThrows<BusinessException> { service.resolveAttributeCodes(listOf("G-1"), listOf("NOPE")) }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("listAttributeGroups：分页返回属性组")
    fun shouldListPaged() {
        service.createAttributeGroup(CreateAttributeGroupRequest(groupCode = "G-1", name = "组一", items = listOf(item("COLOR"))))
        service.createAttributeGroup(CreateAttributeGroupRequest(groupCode = "G-2", name = "组二", items = listOf(item("SIZE"))))

        val page = service.listAttributeGroups(PageRequest.of(0, 10))

        assertThat(page.total).isEqualTo(2)
        assertThat(page.content.map { it.groupCode }).containsExactlyInAnyOrder("G-1", "G-2")
    }
}
