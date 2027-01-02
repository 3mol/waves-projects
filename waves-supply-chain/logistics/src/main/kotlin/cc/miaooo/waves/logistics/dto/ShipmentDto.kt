package cc.miaooo.waves.logistics.dto

import cc.miaooo.waves.common.enum.ShipmentStatus
import jakarta.validation.constraints.NotBlank
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateShipmentRequest(
    @field:NotBlank(message = "运单编码不能为空")
    val shipmentCode: String,

    @field:NotBlank(message = "包裹编码不能为空")
    val packageCode: String,

    @field:NotBlank(message = "渠道编码不能为空")
    val channelCode: String,

    val destinationCountry: String = "",

    val destinationZone: String = "",

    val weight: BigDecimal? = null,

    val currencyCode: String = "CNY",

    val logisticsAttributes: List<String> = emptyList()
)

data class CreateShipmentEventRequest(
    val eventTime: LocalDateTime = LocalDateTime.now(),
    val location: String = "",
    @field:NotBlank(message = "事件描述不能为空")
    val description: String,
    val statusCode: String? = null
)

data class ExceptionRequest(
    @field:NotBlank(message = "异常描述不能为空")
    val description: String
)

data class ShipmentResponse(
    val id: Long?,
    val shipmentCode: String,
    val packageCode: String,
    val channelCode: String,
    val trackingNo: String,
    val status: ShipmentStatus,
    val freight: BigDecimal?,
    val currencyCode: String = "CNY",
    val destinationCountry: String,
    val destinationZone: String,
    val weight: BigDecimal?,
    val logisticsAttributes: List<String>,
    val events: List<ShipmentEventResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class ShipmentEventResponse(
    val id: Long,
    val shipmentCode: String,
    val eventTime: LocalDateTime,
    val location: String,
    val description: String,
    val statusCode: String?
)
