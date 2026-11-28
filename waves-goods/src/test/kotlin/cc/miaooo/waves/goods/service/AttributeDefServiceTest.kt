package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.UpdateAttributeDefRequest
import cc.miaooo.waves.goods.repository.InMemoryAttributeDefRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageRequest

@Tag("goods")
class AttributeDefServiceTest {

    private lateinit var service: AttributeDefService

    @BeforeEach
    fun setUp() {
        service = AttributeDefService(InMemoryAttributeDefRepository())
    }

    private fun createRequest(
        code: String = "COLOR",
        valueType: AttributeValueType = AttributeValueType.ENUM,
        options: List<String> = listOf("RED", "BLUE"),
    ) = CreateAttributeDefRequest(
        code = code,
        name = "颜色",
        valueType = valueType,
        unit = "",
        options = options,
    )

    @Test
    @DisplayName("create：属性编码重复时被拒绝 1011")
    fun shouldRejectDuplicateCodeOnCreate() {
        service.createAttributeDef(createRequest())

        val e = assertThrows<BusinessException> { service.createAttributeDef(createRequest()) }
        assertEquals(BusinessException.ATTR_DEF_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：成功保存枚举型属性与选项")
    fun shouldCreateEnumDef() {
        val response = service.createAttributeDef(createRequest())

        assertThat(response.id).isNotNull()
        assertThat(response.code).isEqualTo("COLOR")
        assertThat(response.name).isEqualTo("颜色")
        assertThat(response.valueType).isEqualTo(AttributeValueType.ENUM)
        assertThat(response.options).containsExactly("RED", "BLUE")
    }

    @Test
    @DisplayName("getAttributeDefById：不存在时被拒绝 1010")
    fun shouldRejectUnknownIdOnGet() {
        val e = assertThrows<BusinessException> { service.getAttributeDefById(999L) }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("getAttributeDefByCode：不存在时被拒绝 1010")
    fun shouldRejectUnknownCodeOnGet() {
        val e = assertThrows<BusinessException> { service.getAttributeDefByCode("NOPE") }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateAttributeDefByCode：不存在时被拒绝 1010")
    fun shouldRejectUpdateUnknownCode() {
        val e = assertThrows<BusinessException> {
            service.updateAttributeDefByCode("NOPE", UpdateAttributeDefRequest(name = "新名称"))
        }
        assertEquals(BusinessException.ATTR_DEF_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateAttributeDefByCode：成功更新名称与选项")
    fun shouldUpdateNameAndOptions() {
        service.createAttributeDef(createRequest())

        val response = service.updateAttributeDefByCode(
            "COLOR",
            UpdateAttributeDefRequest(
                name = "颜色（新）",
                valueType = AttributeValueType.ENUM,
                options = listOf("RED", "GREEN"),
            ),
        )

        assertThat(response.name).isEqualTo("颜色（新）")
        assertThat(response.options).containsExactly("RED", "GREEN")
    }

    @Test
    @DisplayName("listAttributeDefs：分页返回属性定义")
    fun shouldListPaged() {
        service.createAttributeDef(createRequest(code = "COLOR"))
        service.createAttributeDef(createRequest(code = "SIZE", valueType = AttributeValueType.TEXT, options = emptyList()))

        val page = service.listAttributeDefs(PageRequest.of(0, 10))

        assertThat(page.total).isEqualTo(2)
        assertThat(page.content.map { it.code }).containsExactlyInAnyOrder("COLOR", "SIZE")
    }
}
