package cc.miaooo.waves.purchase.dto

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

data class CreatePurchaseOrderRequest(
    @field:NotBlank(message = "采购单编码不能为空")
    val purchaseOrderCode: String,

    @field:NotBlank(message = "供应商编码不能为空")
    val supplierCode: String,

    @field:NotEmpty(message = "采购单项不能为空")
    @field:Valid
    val items: List<PurchaseOrderItemRequest>
)

data class UpdatePurchaseOrderRequest(
    @field:NotBlank(message = "供应商编码不能为空")
    val supplierCode: String,

    @field:NotEmpty(message = "采购单项不能为空")
    @field:Valid
    val items: List<PurchaseOrderItemRequest>
)

data class PurchaseOrderItemRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotNull(message = "采购数量不能为空")
    @field:Min(value = 1, message = "采购数量必须大于0")
    val quantity: Int,

    @field:NotNull(message = "单价不能为空")
    @field:Min(value = 0, message = "单价不能为负数")
    val unitPrice: BigDecimal
)

data class PurchaseOrderResponse(
    val id: Long?,
    val purchaseOrderCode: String,
    val supplierCode: String,
    val status: PurchaseOrderStatus,
    val totalAmount: BigDecimal,
    val items: List<PurchaseOrderItemResponse>
)

data class PurchaseOrderItemResponse(
    val skuCode: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
    val receivedQuantity: Int
)
