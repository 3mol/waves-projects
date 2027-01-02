package cc.miaooo.waves.logistics.dto

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.ShipmentStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateMultiPackageShipmentRequest(
    @field:NotBlank(message = "货件编码不能为空")
    val shipmentCode: String,

    @field:NotEmpty(message = "货件箱子不能为空")
    @field:Valid
    val boxes: List<MultiPackageShipmentBoxRequest>,

    @field:NotBlank(message = "目的仓库不能为空")
    val destinationWarehouseCode: String,

    @field:NotBlank(message = "渠道编码不能为空")
    val channelCode: String,

    val destinationCountry: String = "",

    val destinationZone: String = "",

    val weight: BigDecimal? = null,

    val currencyCode: String = "CNY",

    val logisticsAttributes: List<String> = emptyList()
)

data class MultiPackageShipmentBoxRequest(
    @field:NotBlank(message = "箱号不能为空")
    val boxCode: String,

    @field:NotBlank(message = "调拨单号不能为空")
    val transferOrderCode: String,

    @field:NotEmpty(message = "箱内明细不能为空")
    @field:Valid
    val items: List<SkuQty>
)

data class DeliverBoxRequest(
    @field:NotBlank(message = "箱号不能为空")
    val boxCode: String
)

data class MultiPackageShipmentResponse(
    val id: Long?,
    val shipmentCode: String,
    val channelCode: String,
    val trackingNo: String,
    val destinationWarehouseCode: String,
    val destinationCountry: String,
    val destinationZone: String,
    val weight: BigDecimal?,
    val freight: BigDecimal?,
    val currencyCode: String = "CNY",
    val logisticsAttributes: List<String>,
    val status: ShipmentStatus,
    val boxes: List<MultiPackageShipmentBoxResponse>,
    val dispatchedAt: LocalDateTime?,
    val completedAt: LocalDateTime?,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class MultiPackageShipmentBoxResponse(
    val id: Long,
    val boxCode: String,
    val transferOrderCode: String,
    val status: BoxStatus,
    val items: List<MultiPackageShipmentBoxItemResponse>,
    val dispatchedAt: LocalDateTime?,
    val deliveredAt: LocalDateTime?
)

data class MultiPackageShipmentBoxItemResponse(
    val id: Long,
    val skuCode: String,
    val quantity: Int
)

@Suppress("unused")
data class DeliverBoxResponse(
    @field:NotNull
    val shipment: MultiPackageShipmentResponse
)
