package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateInboundOrderRequest(
    @field:NotBlank(message = "入库单编码不能为空")
    val inboundOrderCode: String,

    @field:NotBlank(message = "仓库编码不能为空")
    val warehouseCode: String,

    val sourceType: InboundSourceType = InboundSourceType.MANUAL,

    val sourceCode: String = "",

    @field:NotEmpty(message = "入库项不能为空")
    @field:Valid
    val items: List<InboundOrderItemRequest>
)

data class InboundOrderItemRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotNull(message = "入库数量不能为空")
    @field:Min(value = 1, message = "入库数量必须大于0")
    val quantity: Int,

    val unitCostBase: BigDecimal? = null,
    val totalCostBase: BigDecimal? = null,
    val currencyCode: String? = null,
    val exchangeRate: BigDecimal? = null,
)

data class InboundOrderResponse(
    val id: Long?,
    val inboundOrderCode: String,
    val warehouseCode: String,
    val sourceType: InboundSourceType,
    val sourceCode: String,
    val status: InboundOrderStatus,
    val items: List<InboundOrderItemResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class InboundOrderItemResponse(
    val skuCode: String,
    val quantity: Int,
    val unitCostBase: BigDecimal? = null,
    val totalCostBase: BigDecimal? = null,
    val currencyCode: String? = null,
    val exchangeRate: BigDecimal? = null,
)
