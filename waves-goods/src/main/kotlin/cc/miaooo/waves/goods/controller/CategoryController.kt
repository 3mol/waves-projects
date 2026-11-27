package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateCategoryRequest
import cc.miaooo.waves.goods.dto.UpdateCategoryRequest
import cc.miaooo.waves.goods.dto.CategoryResponse
import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.security.RequirePermission
import cc.miaooo.waves.goods.service.CategoryService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/category")
class CategoryController(private val categoryService: CategoryService) {

    @RequirePermission(GoodsPermission.CATEGORY_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateCategoryRequest): ResponseDto<CategoryResponse> {
        return ResponseDto.success(categoryService.createCategory(request))
    }

    @RequirePermission(GoodsPermission.CATEGORY_READ)
    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<CategoryResponse> {
        return ResponseDto.success(categoryService.getCategoryById(id))
    }

    @RequirePermission(GoodsPermission.CATEGORY_READ)
    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<CategoryResponse> {
        return ResponseDto.success(categoryService.getCategoryByCode(code))
    }

    @RequirePermission(GoodsPermission.CATEGORY_WRITE)
    @PutMapping("/code/{code}")
    fun updateByCode(
        @PathVariable code: String,
        @Valid @RequestBody request: UpdateCategoryRequest
    ): ResponseDto<CategoryResponse> {
        return ResponseDto.success(categoryService.updateCategoryByCode(code, request))
    }

    @RequirePermission(GoodsPermission.CATEGORY_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<CategoryResponse>> {
        return ResponseDto.success(categoryService.listCategories(PageRequest.of(page, size)))
    }

}
