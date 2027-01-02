package cc.miaooo.waves.transfer.dto

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.enum.BoxStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateFulfillmentRequest(
    @field:NotBlank val fulfillmentCode: String,
    @field:NotEmpty val memberOrderCodes: List<String>,
    val remark: String? = null,
)

data class AddMemberRequest(
    @field:NotBlank val transferOrderCode: String,
)

data class AddFulfillmentBoxRequest(
    @field:NotBlank val boxCode: String,
    @field:NotEmpty @field:Valid val items: List<SkuQty>,
    /** 按单装箱提示（可空，非权威）：交运分配优先遵循 */
    val packForOrderCode: String? = null,
)

data class MeasureBoxRequest(
    val weight: BigDecimal? = null,
    val length: BigDecimal? = null,
    val width: BigDecimal? = null,
    val height: BigDecimal? = null,
)

data class DispatchFulfillmentRequest(
    @field:NotEmpty val boxCodes: List<String>,
    @field:NotBlank val channelCode: String,
    val destinationCountry: String = "",
    val destinationZone: String = "",
    val logisticsAttributes: List<String> = emptyList(),
)

data class FulfillmentResponse(
    val fulfillmentCode: String,
    val status: String,
    val toWarehouseCode: String,
    val channelCode: String?,
    val memberOrderCodes: List<String>,
    val remark: String?,
    val boxes: List<BoxResponse>,
    val inboundLinks: List<InboundLinkResponse>,
    val allocations: List<AllocationResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class InboundLinkResponse(
    val shipmentCode: String,
    val inboundOrderCode: String,
    val confirmed: Boolean,
)

data class AllocationResponse(
    val shipmentCode: String,
    val transferOrderCode: String,
    val skuCode: String,
    val quantity: Int,
)

data class FulfillmentMemberResponse(
    val transferOrderCode: String,
    val status: String?,
    val fulfillmentCode: String?,
    val joined: Boolean,
)

data class BoxResponse(
    val id: Long?,
    val boxCode: String,
    /** 按单装箱提示（可空时为空串）；单据归属以交运分配为准 */
    val transferOrderCode: String,
    val status: BoxStatus,
    val shipmentCode: String?,
    val inboundOrderCode: String?,
    val items: List<BoxItemResponse>,
    val weight: BigDecimal?,
    val dispatchedAt: LocalDateTime?,
    val deliveredAt: LocalDateTime?,
)

data class BoxItemResponse(
    val skuCode: String,
    val quantity: Int
)

data class DispatchResponse(
    val shipmentCode: String,
    val trackingNo: String
)
