package cc.miaooo.waves.order.dto

import cc.miaooo.waves.common.enum.FulfillmentStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.time.LocalDateTime

data class CreateFulfillmentOrderRequest(
    @field:NotBlank(message = "履约单编码不能为空")
    val fulfillmentOrderCode: String,

    @field:NotBlank(message = "销售订单编码不能为空")
    val salesOrderCode: String,

    @field:NotBlank(message = "仓库编码不能为空")
    val warehouseCode: String,

    @field:NotEmpty(message = "履约项不能为空")
    @field:Valid
    val items: List<FulfillmentItemRequest>
)

data class FulfillmentItemRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotNull(message = "数量不能为空")
    @field:Min(value = 1, message = "数量必须大于0")
    val quantity: Int
)

data class FulfillmentOrderResponse(
    val id: Long?,
    val fulfillmentOrderCode: String,
    val salesOrderCode: String,
    val warehouseCode: String,
    val outboundOrderCode: String?,
    val status: FulfillmentStatus,
    val items: List<FulfillmentItemResponse>,
    val packages: List<PackageResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class FulfillmentItemResponse(
    val skuCode: String,
    val quantity: Int
)
