package cc.miaooo.waves.goods.dto

import cc.miaooo.waves.common.enum.AttributeValueType
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateAttributeDefRequest(
    @field:NotBlank(message = "属性编码不能为空")
    val code: String,

    @field:NotBlank(message = "属性名称不能为空")
    val name: String,

    val valueType: AttributeValueType = AttributeValueType.TEXT,

    val unit: String = "",

    val options: List<String> = emptyList()
)

data class UpdateAttributeDefRequest(
    @field:NotBlank(message = "属性名称不能为空")
    val name: String,

    val valueType: AttributeValueType = AttributeValueType.TEXT,

    val unit: String = "",

    val options: List<String> = emptyList()
)

data class AttributeDefResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val valueType: AttributeValueType,
    val unit: String,
    val options: List<String>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)
