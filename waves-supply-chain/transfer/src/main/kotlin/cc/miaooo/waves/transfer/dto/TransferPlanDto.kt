package cc.miaooo.waves.transfer.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import java.time.LocalDateTime

data class CreateTransferPlanRequest(
    @field:NotBlank val transferPlanCode: String,
    val remark: String? = null,
)

data class QuotaLineRequest(
    @field:NotBlank val toWarehouseCode: String,
    @field:NotBlank val skuCode: String,
    @field:Positive val quantity: Int,
)

data class ImportQuotaBatchRequest(
    @field:NotBlank val importTaskCode: String,
    @field:NotNull val lines: List<QuotaLineRequest>,
)

/** 批量导入项：一个计划的一批行（C2-1：按聚合实例切分） */
data class ImportQuotaBatchItem(
    @field:NotBlank val transferPlanCode: String,
    @field:NotBlank val importTaskCode: String,
    @field:NotNull val lines: List<QuotaLineRequest>,
)

/** 批量导入逐条结果（C2-3：聚合内原子、聚合间逐个，失败条目不影响成功条目） */
data class ImportQuotaBatchResult(
    val transferPlanCode: String,
    val importTaskCode: String,
    val succeeded: Boolean,
    val code: Int? = null,
    val message: String? = null,
)

data class QuotaBatchResponse(
    val batchCode: String,
    val importTaskCode: String,
    val lines: List<QuotaLineResponse>,
)

data class QuotaLineResponse(
    val toWarehouseCode: String,
    val skuCode: String,
    val quantity: Int,
)

data class TransferPlanResponse(
    val transferPlanCode: String,
    val status: String,
    val remark: String?,
    val batches: List<QuotaBatchResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class QuotaRemainingResponse(
    val toWarehouseCode: String,
    val skuCode: String,
    val remaining: Int,
)
