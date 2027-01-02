package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.OutboundSourceType
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateOutboundOrderRequest(
    @field:NotBlank(message = "出库单编码不能为空")
    val outboundOrderCode: String,

    @field:NotBlank(message = "仓库编码不能为空")
    val warehouseCode: String,

    val sourceType: OutboundSourceType = OutboundSourceType.MANUAL,

    val sourceCode: String = "",

    @field:NotEmpty(message = "出库项不能为空")
    @field:Valid
    val items: List<OutboundOrderItemRequest>
)

data class OutboundOrderItemRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotNull(message = "出库数量不能为空")
    @field:Min(value = 1, message = "出库数量必须大于0")
    val quantity: Int,

    val unitCostBase: BigDecimal? = null,
    val totalCostBase: BigDecimal? = null,
    val currencyCode: String? = null,
    val exchangeRate: BigDecimal? = null,
)

data class OutboundOrderResponse(
    val id: Long?,
    val outboundOrderCode: String,
    val warehouseCode: String,
    val sourceType: OutboundSourceType,
    val sourceCode: String,
    val status: OutboundOrderStatus,
    val items: List<OutboundOrderItemResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class OutboundOrderItemResponse(
    val skuCode: String,
    val quantity: Int,
    val confirmedQuantity: Int = 0,
    val unitCostBase: BigDecimal? = null,
    val totalCostBase: BigDecimal? = null,
    val currencyCode: String? = null,
    val exchangeRate: BigDecimal? = null,
)
