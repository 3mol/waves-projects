package cc.miaooo.waves.logistics.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateFreightTemplateRequest(
    @field:NotBlank(message = "模板编码不能为空")
    val code: String,

    @field:NotBlank(message = "渠道编码不能为空")
    val channelCode: String,

    @field:NotBlank(message = "目的区域不能为空")
    val destinationZone: String,

    @field:NotNull(message = "首重不能为空")
    val firstWeight: BigDecimal,

    @field:NotNull(message = "首重运费不能为空")
    val firstWeightPrice: BigDecimal,

    @field:NotNull(message = "续重单位不能为空")
    val additionalWeight: BigDecimal,

    @field:NotNull(message = "续重运费不能为空")
    val additionalWeightPrice: BigDecimal
)

data class UpdateFreightTemplateRequest(
    val firstWeight: BigDecimal? = null,
    val firstWeightPrice: BigDecimal? = null,
    val additionalWeight: BigDecimal? = null,
    val additionalWeightPrice: BigDecimal? = null
)

data class FreightTemplateResponse(
    val id: Long?,
    val code: String,
    val channelCode: String,
    val destinationZone: String,
    val firstWeight: BigDecimal,
    val firstWeightPrice: BigDecimal,
    val additionalWeight: BigDecimal,
    val additionalWeightPrice: BigDecimal,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)
