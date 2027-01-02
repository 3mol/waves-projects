package cc.miaooo.waves.goods.dto

import jakarta.validation.constraints.NotBlank
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateSpuRequest(
    @field:NotBlank(message = "SPU编码不能为空")
    val spuCode: String,

    @field:NotBlank(message = "产品名称不能为空")
    val name: String,

    val description: String = "",

    @field:NotBlank(message = "分类编码不能为空")
    val categoryCode: String,

    @field:NotBlank(message = "品牌不能为空")
    val brand: String,

    val images: String = "",

    val attributeGroupCodes: List<String> = emptyList(),

    val extraAttributeCodes: List<String> = emptyList()
)

data class UpdateSpuRequest(
    @field:NotBlank(message = "产品名称不能为空")
    val name: String,

    val description: String = "",

    @field:NotBlank(message = "分类编码不能为空")
    val categoryCode: String,

    @field:NotBlank(message = "品牌不能为空")
    val brand: String,

    val images: String = "",

    val attributeGroupCodes: List<String> = emptyList(),

    val extraAttributeCodes: List<String> = emptyList()
)

data class SpuResponse(
    val id: Long?,
    val spuCode: String,
    val name: String,
    val description: String,
    val categoryCode: String,
    val categoryName: String,
    val brand: String,
    val images: String,
    val status: Int,
    val attributeGroupCodes: List<String>,
    val extraAttributeCodes: List<String>,
    val resolvedAttributes: List<ResolvedAttributeResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)

data class SpuDetailResponse(
    val id: Long?,
    val spuCode: String,
    val name: String,
    val description: String,
    val categoryCode: String,
    val categoryName: String,
    val brand: String,
    val images: String,
    val status: Int,
    val attributeGroupCodes: List<String>,
    val extraAttributeCodes: List<String>,
    val resolvedAttributes: List<ResolvedAttributeResponse>,
    val skus: List<SkuSummaryResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)

data class SkuSummaryResponse(
    val id: Long?,
    val skuCode: String,
    val name: String,
    val type: String,
    val price: BigDecimal,
    val status: Int,
    val images: String = ""
)

/** SPU 下拉/检索选项（导入数据源等场景）：code + 名称轻量响应。 */
data class SpuOptionResponse(
    val spuCode: String,
    val name: String
)

/** SPU 批量存在性请求（在线表格整列校验用）。 */
data class SpuExistenceRequest(
    val values: List<String>
)

/** SPU 批量存在性结果：与请求 values 等长同序，全等判定。 */
data class SpuExistenceResponse(
    val value: String,
    val exists: Boolean,
    val name: String? = null
)
