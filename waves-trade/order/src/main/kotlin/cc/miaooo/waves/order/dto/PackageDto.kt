package cc.miaooo.waves.order.dto

import cc.miaooo.waves.common.enum.PackageStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreatePackageRequest(
    @field:NotBlank(message = "包裹编码不能为空")
    val packageCode: String,

    @field:NotBlank(message = "履约单编码不能为空")
    val fulfillmentOrderCode: String,

    @field:NotEmpty(message = "包裹项不能为空")
    @field:Valid
    val items: List<PackageItemRequest>
)

data class PackageItemRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotNull(message = "数量不能为空")
    @field:Min(value = 1, message = "数量必须大于0")
    val quantity: Int
)

data class WeighRequest(
    @field:NotNull(message = "重量不能为空")
    val weight: BigDecimal
)

data class HandoverRequest(
    val channelCode: String,
    val destinationCountry: String,
    val destinationZone: String,
    val logisticsAttributes: List<String> = emptyList()
)

data class PackageResponse(
    val id: Long?,
    val packageCode: String,
    val fulfillmentOrderCode: String,
    val weight: BigDecimal?,
    val shipmentCode: String?,
    val status: PackageStatus,
    val items: List<PackageItemResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class PackageItemResponse(
    val skuCode: String,
    val quantity: Int
)
