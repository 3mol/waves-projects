package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.CategoryResponse
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.UpdateCategoryRequest
import cc.miaooo.waves.goods.entity.Category
import cc.miaooo.waves.goods.repository.CategoryRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class CategoryService(private val categoryRepository: CategoryRepository) {

    fun createCategory(request: CreateCategoryRequest): CategoryResponse {
        if (categoryRepository.existsByCode(request.code)) {
            throw BusinessException(BusinessException.CATEGORY_CODE_DUPLICATE, "分类编码已存在: ${request.code}")
        }
        val category = Category().apply {
            code = request.code
            name = request.name
        }
        categoryRepository.save(category)
        return toResponse(category)
    }

    fun getCategoryById(id: Long): CategoryResponse {
        val category = categoryRepository.findById(id)
            ?: throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "分类不存在: $id")
        return toResponse(category)
    }

    fun getCategoryByCode(code: String): CategoryResponse {
        val category = categoryRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "分类不存在: $code")
        return toResponse(category)
    }

    fun updateCategoryByCode(code: String, request: UpdateCategoryRequest): CategoryResponse {
        val category = categoryRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "分类不存在: $code")
        category.name = request.name
        categoryRepository.save(category)
        return toResponse(category)
    }

    fun listCategories(pageable: Pageable): PageResponse<CategoryResponse> =
        categoryRepository.findAll(pageable).toResponse(::toResponse)

    fun existsByCode(code: String): Boolean {
        return categoryRepository.existsByCode(code)
    }

    private fun toResponse(category: Category) = CategoryResponse(
        id = category.id,
        code = category.code,
        name = category.name,
        createdAt = category.createdAt,
        updatedAt = category.updatedAt
    )

}
