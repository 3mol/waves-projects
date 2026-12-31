package cc.miaooo.waves.goods.dto

import cc.miaooo.waves.common.enum.AttributeValueType
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateAttributeGroupRequest(
    @field:NotBlank(message = "属性组编码不能为空")
    val groupCode: String,

    @field:NotBlank(message = "属性组名称不能为空")
    val name: String,

    val items: List<AttributeGroupItemRequest> = emptyList()
)

data class UpdateAttributeGroupRequest(
    @field:NotBlank(message = "属性组名称不能为空")
    val name: String,

    val items: List<AttributeGroupItemRequest> = emptyList()
)

data class AttributeGroupItemRequest(
    @field:NotBlank(message = "属性编码不能为空")
    val attributeCode: String,

    val required: Boolean = false
)

data class AttributeGroupResponse(
    val id: Long?,
    val groupCode: String,
    val name: String,
    val items: List<AttributeGroupItemResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)

data class AttributeGroupItemResponse(
    val attributeCode: String,
    val attributeName: String,
    val valueType: AttributeValueType,
    val unit: String,
    val options: List<String>,
    val required: Boolean
)

data class ResolvedAttributeResponse(
    val code: String,
    val name: String,
    val valueType: AttributeValueType,
    val unit: String,
    val options: List<String>,
    val required: Boolean
)
