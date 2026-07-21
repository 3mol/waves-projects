package cc.miaooo.waves.goods.dto

import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateCategoryRequest(
    @field:NotBlank(message = "分类编码不能为空")
    val code: String,

    @field:NotBlank(message = "分类名称不能为空")
    val name: String
)

data class UpdateCategoryRequest(
    @field:NotBlank(message = "分类名称不能为空")
    val name: String
)

data class CategoryResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)
