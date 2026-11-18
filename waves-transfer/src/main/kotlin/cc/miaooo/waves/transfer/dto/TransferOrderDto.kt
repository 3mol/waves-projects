package cc.miaooo.waves.transfer.dto

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.TransferStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDateTime

data class CreateTransferOrderRequest(
    @field:NotBlank(message = "调拨单编码不能为空")
    val transferOrderCode: String,

    /** 关联调拨计划编码（confirm 时必填） */
    val transferPlanCode: String? = null,

    @field:NotBlank(message = "源仓库不能为空")
    val fromWarehouseCode: String,

    @field:NotBlank(message = "目标仓库不能为空")
    val toWarehouseCode: String,

    @field:NotEmpty(message = "调拨明细不能为空")
    @field:Valid
    val items: List<TransferItemRequest>,

    val remark: String? = null
)

/** DRAFT 整行替换（02 文档 §5） */
data class ReplaceItemsRequest(
    val transferPlanCode: String? = null,
    @field:NotEmpty(message = "调拨明细不能为空")
    @field:Valid
    val items: List<TransferItemRequest>,
)

/** 部分取消（02 文档 §5 cancelItems） */
data class CancelItemsRequest(
    @field:NotEmpty(message = "取消明细不能为空")
    @field:Valid
    val items: List<SkuQty>,

    val reason: String? = null,
)

data class CancelTransferRequest(
    val reason: String? = null,
)

data class TransferItemRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    val skuCode: String,

    @field:NotNull(message = "调拨数量不能为空")
    @field:Min(value = 1, message = "调拨数量必须大于0")
    val quantity: Int
)

data class AddBoxRequest(
    @field:NotBlank(message = "箱号不能为空")
    val boxCode: String,

    @field:NotEmpty(message = "箱内明细不能为空")
    @field:Valid
    val items: List<SkuQty>
)

data class DispatchRequest(
    @field:NotEmpty(message = "交运箱号不能为空")
    val boxCodes: List<String>,

    @field:NotBlank(message = "渠道编码不能为空")
    val channelCode: String,

    val destinationCountry: String = "",

    val destinationZone: String = "",

    val weight: BigDecimal? = null,

    val logisticsAttributes: List<String> = emptyList()
)

data class TransferOrderResponse(
    val id: Long?,
    val transferOrderCode: String,
    val transferPlanCode: String?,
    val fromWarehouseCode: String,
    val toWarehouseCode: String,
    val status: TransferStatus,
    val fulfillmentCode: String?,
    val outboundOrderCode: String?,
    val remark: String?,
    val labels: List<String>,
    val items: List<TransferItemResponse>,
    val boxes: List<BoxResponse>,
    val confirmedAt: LocalDateTime?,
    val completedAt: LocalDateTime?,
    val cancelledAt: LocalDateTime?
)

data class TransferItemResponse(
    val skuCode: String,
    val quantity: Int,
    val dispatchedQuantity: Int,
    val deliveredQuantity: Int,
    val cancelledQuantity: Int = 0,
)

/** 数量流水查询（审计/回溯，02 文档 §11） */
data class TransferFlowResponse(
    val skuCode: String,
    val kind: String,
    val qty: Int,
    val sourceRef: String,
    val operatorId: String,
    val createdAt: LocalDateTime,
)

data class BoxResponse(
    val id: Long?,
    val boxCode: String,
    val transferOrderCode: String,
    val status: BoxStatus,
    val shipmentCode: String?,
    val items: List<BoxItemResponse>,
    val dispatchedAt: LocalDateTime?,
    val deliveredAt: LocalDateTime?
)

data class BoxItemResponse(
    val skuCode: String,
    val quantity: Int
)

data class DispatchResponse(
    val shipmentCode: String,
    val trackingNo: String
)
