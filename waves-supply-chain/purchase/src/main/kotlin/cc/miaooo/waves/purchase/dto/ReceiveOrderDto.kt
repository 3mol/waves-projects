package cc.miaooo.waves.purchase.dto

import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.time.LocalDateTime

data class CreateReceiveOrderRequest(
    @field:NotBlank(message = "收货单编码不能为空")
    val receiveOrderCode: String,

    @field:NotBlank(message = "供应商编码不能为空")
    val supplierCode: String,

    @field:NotBlank(message = "仓库编码不能为空")
    val warehouseCode: String,

    @field:NotEmpty(message = "收货项不能为空")
    @field:Valid
    val items: List<ReceiveOrderItemRequest>
)

data class ReceiveOrderItemRequest(
    @field:NotBlank(message = "采购单编码不能为空")
    val purchaseOrderCode: String,

    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotNull(message = "收货数量不能为空")
    @field:Min(value = 1, message = "收货数量必须大于0")
    val quantity: Int
)

data class ReceiveOrderResponse(
    val id: Long?,
    val receiveOrderCode: String,
    val supplierCode: String,
    val warehouseCode: String,
    val status: ReceiveOrderStatus,
    val items: List<ReceiveOrderItemResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class ReceiveOrderItemResponse(
    val purchaseOrderCode: String,
    val skuCode: String,
    val quantity: Int
)
