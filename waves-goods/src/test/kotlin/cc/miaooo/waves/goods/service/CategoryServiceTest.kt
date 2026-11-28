package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.UpdateCategoryRequest
import cc.miaooo.waves.goods.repository.InMemoryCategoryRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageRequest

@Tag("goods")
class CategoryServiceTest {

    private lateinit var service: CategoryService

    @BeforeEach
    fun setUp() {
        service = CategoryService(InMemoryCategoryRepository())
    }

    @Test
    @DisplayName("create：分类编码重复时被拒绝 1017")
    fun shouldRejectDuplicateCodeOnCreate() {
        service.createCategory(CreateCategoryRequest(code = "CAT-1", name = "服装"))

        val e = assertThrows<BusinessException> { service.createCategory(CreateCategoryRequest(code = "CAT-1", name = "重复")) }
        assertEquals(BusinessException.CATEGORY_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：成功保存分类")
    fun shouldCreateCategory() {
        val response = service.createCategory(CreateCategoryRequest(code = "CAT-1", name = "服装"))

        assertThat(response.id).isNotNull()
        assertThat(response.code).isEqualTo("CAT-1")
        assertThat(response.name).isEqualTo("服装")
        assertThat(service.existsByCode("CAT-1")).isTrue()
    }

    @Test
    @DisplayName("getCategoryById 与 getCategoryByCode：不存在时被拒绝 1016")
    fun shouldRejectUnknownCategoryOnGet() {
        val e1 = assertThrows<BusinessException> { service.getCategoryById(999L) }
        assertEquals(BusinessException.CATEGORY_NOT_FOUND, e1.code)

        val e2 = assertThrows<BusinessException> { service.getCategoryByCode("CAT-NOPE") }
        assertEquals(BusinessException.CATEGORY_NOT_FOUND, e2.code)
    }

    @Test
    @DisplayName("updateCategoryByCode：不存在时被拒绝 1016")
    fun shouldRejectUpdateUnknownCode() {
        val e = assertThrows<BusinessException> {
            service.updateCategoryByCode("CAT-NOPE", UpdateCategoryRequest(name = "新名称"))
        }
        assertEquals(BusinessException.CATEGORY_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateCategoryByCode：成功改名")
    fun shouldRenameCategory() {
        service.createCategory(CreateCategoryRequest(code = "CAT-1", name = "服装"))

        val response = service.updateCategoryByCode("CAT-1", UpdateCategoryRequest(name = "服饰"))

        assertThat(response.name).isEqualTo("服饰")
        assertThat(service.listCategories(PageRequest.of(0, 10)).total).isEqualTo(1)
    }
}
