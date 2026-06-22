package cc.miaooo.waves.logistics.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

data class CalculateFreightRequest(
    @field:NotBlank(message = "渠道编码不能为空")
    val channelCode: String,

    @field:NotBlank(message = "目的区域不能为空")
    val destinationZone: String,

    @field:NotNull(message = "重量不能为空")
    val weight: BigDecimal
)

data class FreightResponse(
    val channelCode: String,
    val destinationZone: String,
    val weight: BigDecimal,
    val freight: BigDecimal,
    val templateCode: String
)
