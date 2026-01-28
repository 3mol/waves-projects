package cc.miaooo.waves.order.dto

import cc.miaooo.waves.common.enum.OrderStatus
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

data class CreateOrderRequest(
    @field:NotNull(message = "商品ID不能为空")
    val goodsId: Long,

    @field:NotNull(message = "数量不能为空")
    @field:Min(value = 1, message = "数量必须大于0")
    val quantity: Int
)

data class OrderResponse(
    val id: Long,
    val goodsId: Long,
    val goodsName: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
    val totalPrice: BigDecimal,
    val status: OrderStatus,
    val userId: String
)

data class OrderDetailResponse(
    val id: Long,
    val goodsId: Long,
    val goodsName: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
    val totalPrice: BigDecimal,
    val status: OrderStatus,
    val userId: String,
    val createdAt: String,
    val updatedAt: String
)
