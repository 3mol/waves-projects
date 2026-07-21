package cc.miaooo.waves.goods.dto

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.enum.SkuType
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

data class CreateSingleSkuRequest(
    @field:NotBlank(message = "SPU编码不能为空")
    val spuCode: String,

    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotBlank(message = "SKU名称不能为空")
    val name: String,

    @field:NotNull(message = "价格不能为空")
    @field:Min(value = 0, message = "价格不能为负数")
    val price: BigDecimal,

    val attributes: List<AttributeRequest> = emptyList()
)

data class CreateBundleSkuRequest(
    @field:NotBlank(message = "SPU编码不能为空")
    val spuCode: String,

    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotBlank(message = "SKU名称不能为空")
    val name: String,

    @field:NotNull(message = "价格不能为空")
    @field:Min(value = 0, message = "价格不能为负数")
    val price: BigDecimal,

    @field:NotEmpty(message = "组合品组件不能为空")
    val components: List<BundleComponentRequest>
)

data class UpdateSkuRequest(
    @field:NotBlank(message = "SKU名称不能为空")
    val name: String,

    @field:NotNull(message = "价格不能为空")
    @field:Min(value = 0, message = "价格不能为负数")
    val price: BigDecimal,

    val attributes: List<AttributeRequest> = emptyList()
)

data class AttributeRequest(
    @field:NotBlank(message = "属性编码不能为空")
    val code: String,

    val value: String = ""
)

data class BundleComponentRequest(
    @field:NotNull(message = "组件SKU ID不能为空")
    val componentSkuId: Long,

    @field:NotNull(message = "组件数量不能为空")
    @field:Min(value = 1, message = "组件数量必须大于0")
    val quantity: Int
)

data class SkuResponse(
    val id: Long?,
    val spuCode: String,
    val skuCode: String,
    val name: String,
    val type: SkuType,
    val price: BigDecimal,
    val status: Int,
    val attributes: List<AttributeTripleResponse>,
    val components: List<BundleComponentResponse>?
)

data class AttributeTripleResponse(
    val code: String,
    val name: String,
    val value: String,
    val unit: String,
    val valueType: AttributeValueType
)

data class BundleComponentResponse(
    val componentSkuId: Long,
    val componentSkuCode: String,
    val componentSkuName: String,
    val quantity: Int
)
