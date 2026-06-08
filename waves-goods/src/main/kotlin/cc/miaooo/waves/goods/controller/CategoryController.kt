package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.CategoryResponse
import cc.miaooo.waves.goods.service.CategoryService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/category")
class CategoryController(private val categoryService: CategoryService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateCategoryRequest): ResponseDto<CategoryResponse> {
        return ResponseDto.success(categoryService.createCategory(request))
    }

    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<CategoryResponse> {
        return ResponseDto.success(categoryService.getCategoryById(id))
    }

    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<CategoryResponse> {
        return ResponseDto.success(categoryService.getCategoryByCode(code))
    }

    @GetMapping
    fun list(): ResponseDto<List<CategoryResponse>> {
        return ResponseDto.success(categoryService.listCategories())
    }

}
