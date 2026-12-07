package cc.miaooo.waves.goods.dto

import cc.miaooo.waves.common.enum.SalesStatus
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateGoodsRequest(
    @field:NotBlank(message = "店铺编码不能为空")
    val shopCode: String,

    @field:NotBlank(message = "平台SKU不能为空")
    val platformSku: String,

    val relatedSkuCode: String? = null,

    @field:NotBlank(message = "销售ID不能为空")
    val salesId: String,

    @field:NotBlank(message = "商品名称不能为空")
    val name: String,

    val salesStatus: SalesStatus = SalesStatus.DRAFT,

    val salesPlatform: String = "",

    val productAttributeGroupCodes: List<String> = emptyList(),
    val extraProductAttributeCodes: List<String> = emptyList(),
    val productAttributes: List<AttributeRequest> = emptyList(),

    val platformAttributeGroupCodes: List<String> = emptyList(),
    val extraPlatformAttributeCodes: List<String> = emptyList(),
    val platformAttributes: List<AttributeRequest> = emptyList(),
)

data class BindShopRequest(
    @field:NotBlank(message = "店铺编码不能为空")
    val shopCode: String,
)

data class LinkSkuRequest(
    @field:NotBlank(message = "关联SKU编码不能为空")
    val relatedSkuCode: String,
)

data class UpdateGoodsStatusRequest(
    val salesStatus: SalesStatus,
)

data class GoodsResponse(
    val id: Long?,
    val shopCode: String,
    val platformSku: String,
    val relatedSkuCode: String?,
    val relatedSkuName: String?,
    val salesId: String,
    val name: String,
    val salesStatus: SalesStatus,
    val salesPlatform: String,
    val productAttributes: List<AttributeTripleResponse>,
    val platformAttributes: List<AttributeTripleResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)
