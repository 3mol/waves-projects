package cc.miaooo.waves.order.dto

import cc.miaooo.waves.common.enum.SalesOrderAbnormalReason
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateSalesOrderRequest(
    @field:NotBlank(message = "销售订单编码不能为空")
    val salesOrderCode: String,

    val platformOrderNo: String = "",

    @field:NotBlank(message = "店铺编码不能为空")
    val shopCode: String,

    val salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT,

    @field:NotEmpty(message = "订单项不能为空")
    @field:Valid
    val items: List<SalesOrderItemRequest>
)

data class SalesOrderItemRequest(
    @field:NotBlank(message = "平台SKU不能为空")
    val platformSku: String,

    @field:NotNull(message = "数量不能为空")
    @field:Min(value = 1, message = "数量必须大于0")
    val quantity: Int,

    @field:NotNull(message = "单价不能为空")
    val unitPrice: BigDecimal
)

data class SalesOrderResponse(
    val id: Long?,
    val salesOrderCode: String,
    val platformOrderNo: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val status: SalesOrderStatus,
    val abnormalReason: SalesOrderAbnormalReason? = null,
    val abnormalDetail: String? = null,
    val totalAmount: BigDecimal,
    val items: List<SalesOrderItemResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class SalesOrderItemResponse(
    val platformSku: String,
    val productSku: String,
    val quantity: Int,
    val unitPrice: BigDecimal
)
