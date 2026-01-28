package cc.miaooo.waves.settlement.dto

import cc.miaooo.waves.common.enum.SettlementStatus
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

data class CreateSettlementRequest(
    @field:NotNull(message = "订单ID不能为空")
    val orderId: Long
)

data class SettlementResponse(
    val id: Long,
    val orderId: Long,
    val orderNo: String,
    val amount: BigDecimal,
    val status: SettlementStatus,
    val userId: String
)

data class SettlementDetailResponse(
    val id: Long,
    val orderId: Long,
    val orderNo: String,
    val amount: BigDecimal,
    val status: SettlementStatus,
    val userId: String,
    val createdAt: String,
    val updatedAt: String
)
