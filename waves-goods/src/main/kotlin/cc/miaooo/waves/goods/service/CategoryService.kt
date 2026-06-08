package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.CategoryResponse
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.entity.Category
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class CategoryService {

    private val categoryMap = ConcurrentHashMap<Long, Category>()
    private val idGenerator = AtomicLong(1)

    fun createCategory(request: CreateCategoryRequest): CategoryResponse {
        if (categoryMap.values.any { it.code == request.code }) {
            throw BusinessException(BusinessException.CATEGORY_CODE_DUPLICATE, "分类编码已存在: ${request.code}")
        }
        val category = Category().apply {
            code = request.code
            name = request.name
        }
        category.id = idGenerator.getAndIncrement()
        categoryMap[category.id!!] = category
        return toResponse(category)
    }

    fun getCategoryById(id: Long): CategoryResponse {
        val category = categoryMap[id]
            ?: throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "分类不存在: $id")
        return toResponse(category)
    }

    fun getCategoryByCode(code: String): CategoryResponse {
        val category = categoryMap.values.find { it.code == code }
            ?: throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "分类不存在: $code")
        return toResponse(category)
    }

    fun listCategories(): List<CategoryResponse> {
        return categoryMap.values.map { toResponse(it) }
    }

    fun existsByCode(code: String): Boolean {
        return categoryMap.values.any { it.code == code }
    }

    private fun toResponse(category: Category) = CategoryResponse(
        id = category.id,
        code = category.code,
        name = category.name,
        createdAt = category.createdAt,
        updatedAt = category.updatedAt
    )

}
