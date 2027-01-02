package cc.miaooo.waves.purchase.dto

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.purchase.entity.DEFAULT_CURRENCY_CODE
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.LocalDateTime

// ====================================================================================================
// 采购附加费用单（归集、分摊预览、过账与红冲）
// ====================================================================================================

/** 按权重分摊时的自定义权重行：`BY_WEIGHT` 下目标单据的每个 SKU 都必须提供大于 0 的权重。 */
data class CostAllocationWeightRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    @field:Size(max = 64, message = "SKU编码长度不能超过64")
    val skuCode: String,

    @field:NotNull(message = "分摊权重不能为空")
    val weight: BigDecimal,
)

/** 附加费用分摊试算入参：只含决定分摊结果的经济要素，不落库。 */
data class PreviewPurchaseCostChargeRequest(
    @field:NotBlank(message = "采购单编码不能为空")
    @field:Size(max = 64, message = "采购单编码长度不能超过64")
    val purchaseOrderCode: String,

    /** 为空时摊到采购单各行；非空时只摊到该已确认收货单的行。 */
    @field:Size(max = 64, message = "收货单编码长度不能超过64")
    val receiveOrderCode: String? = null,

    @field:NotNull(message = "分摊方法不能为空")
    val allocationMethod: CostAllocationMethod,

    /** 费用金额（原币），必须大于 0。 */
    @field:NotNull(message = "费用金额不能为空")
    val amount: BigDecimal,

    /** 费用币种代码，默认 CNY。 */
    @field:Size(max = 16, message = "币种代码长度不能超过16")
    val currencyCode: String = DEFAULT_CURRENCY_CODE,

    /** 费用原币到本位币的汇率；外币未传时按当日解析基础数据汇率。 */
    val exchangeRate: BigDecimal? = null,

    /** 仅 `BY_WEIGHT` 使用。 */
    @field:Valid
    val weights: List<CostAllocationWeightRequest> = emptyList(),
)

data class CreatePurchaseCostChargeRequest(
    @field:NotBlank(message = "费用单编码不能为空")
    @field:Size(max = 64, message = "费用单编码长度不能超过64")
    val chargeCode: String,

    @field:NotBlank(message = "采购单编码不能为空")
    @field:Size(max = 64, message = "采购单编码长度不能超过64")
    val purchaseOrderCode: String,

    /** 为空时摊到采购单各行；非空时只摊到该已确认收货单的行。 */
    @field:Size(max = 64, message = "收货单编码长度不能超过64")
    val receiveOrderCode: String? = null,

    /** 费用项类型编码，须命中 COST_ITEM_TYPE 字典。 */
    @field:NotBlank(message = "费用项类型不能为空")
    @field:Size(max = 32, message = "费用项类型长度不能超过32")
    val costItemType: String,

    @field:NotNull(message = "分摊方法不能为空")
    val allocationMethod: CostAllocationMethod,

    /** 是否计入存货到仓成本；false 只进往来费用结算。 */
    val capitalizable: Boolean = true,

    /** 费用币种代码，默认 CNY。 */
    @field:Size(max = 16, message = "币种代码长度不能超过16")
    val currencyCode: String = DEFAULT_CURRENCY_CODE,

    /** 费用原币到本位币的汇率；外币未传时按当日解析基础数据汇率。 */
    val exchangeRate: BigDecimal? = null,

    /** 费用金额（原币），必须大于 0。 */
    @field:NotNull(message = "费用金额不能为空")
    @field:DecimalMin(value = "0", inclusive = false, message = "费用金额必须大于0")
    val amount: BigDecimal,

    /** 往来方类型，仅支持 SUPPLIER（供应商）与 LOGISTICS（物流商）。 */
    @field:NotNull(message = "往来方类型不能为空")
    val counterpartyType: CounterpartyType,

    @field:NotBlank(message = "往来方编码不能为空")
    @field:Size(max = 64, message = "往来方编码长度不能超过64")
    val counterpartyCode: String,

    /** 是否生成往来结算明细（应付），默认生成。 */
    val generateSettlement: Boolean = true,

    /** 费用事由。 */
    @field:Size(max = 255, message = "费用事由长度不能超过255")
    val reason: String? = null,

    /** 仅 `BY_WEIGHT` 使用。 */
    @field:Valid
    val weights: List<CostAllocationWeightRequest> = emptyList(),
)

data class ReversePurchaseCostChargeRequest(
    @field:NotBlank(message = "红冲原因不能为空")
    @field:Size(max = 255, message = "红冲原因长度不能超过255")
    val reason: String,
)

data class PurchaseCostChargeResponse(
    val id: Long?,
    val chargeCode: String,
    val purchaseOrderCode: String,
    val receiveOrderCode: String?,
    val costItemType: String,
    val allocationMethod: CostAllocationMethod,
    val capitalizable: Boolean,
    val currencyCode: String,
    val exchangeRate: BigDecimal,
    /** 费用金额（原币）：红字费用单为负。 */
    val amount: BigDecimal,
    /** 费用金额（本位币）：红字费用单为负。 */
    val amountBase: BigDecimal,
    val counterpartyType: CounterpartyType,
    val counterpartyCode: String,
    val generateSettlement: Boolean,
    val status: PurchaseCostChargeStatus,
    /** 红字单上为被冲销的原单编码；已红冲的原单上为对应红字单编码。 */
    val reversedChargeCode: String?,
    val reason: String?,
    val operatorId: String?,
    val postedAt: LocalDateTime?,
    val allocations: List<PurchaseCostChargeAllocationResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class PurchaseCostChargeAllocationResponse(
    val skuCode: String,
    /** 分摊权重基数：按金额为行未税货款、按数量为行数量、按权重为自定义权重。 */
    val weightBasis: BigDecimal,
    val allocatedAmountBase: BigDecimal,
)

/** 分摊试算结果：各 SKU 分摊本位币金额之和严格等于 `amountBase`。 */
data class PurchaseCostChargeAllocationPreviewResponse(
    val purchaseOrderCode: String,
    val receiveOrderCode: String?,
    val allocationMethod: CostAllocationMethod,
    val currencyCode: String,
    val exchangeRate: BigDecimal,
    val amount: BigDecimal,
    val amountBase: BigDecimal,
    val totalWeightBasis: BigDecimal,
    val allocations: List<PurchaseCostChargeAllocationResponse>,
)

// ====================================================================================================
// 采购事后价差调账单（红冲 / 蓝减 / 蓝补）
// ====================================================================================================

data class CreatePurchasePriceAdjustmentRequest(
    @field:NotBlank(message = "调账单编码不能为空")
    @field:Size(max = 64, message = "调账单编码长度不能超过64")
    val adjustmentCode: String,

    /** 关联的已确认收货单编码。 */
    @field:NotBlank(message = "收货单编码不能为空")
    @field:Size(max = 64, message = "收货单编码长度不能超过64")
    val receiveOrderCode: String,

    /** 仅支持 RED_REVERSAL / BLUE_DEDUCTION / BLUE_SUPPLEMENT。 */
    @field:NotNull(message = "调账类型不能为空")
    val adjustmentType: CostAdjustmentType,

    /** 存货价格快照修改模式，默认当期即时重算。 */
    val snapshotMode: CostAdjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,

    /** 是否同步调整供应商应付，默认调整。 */
    val adjustSettlement: Boolean = true,

    @field:NotBlank(message = "原因码不能为空")
    @field:Size(max = 64, message = "原因码长度不能超过64")
    val reasonCode: String,

    @field:NotBlank(message = "原因说明不能为空")
    @field:Size(max = 500, message = "原因说明长度不能超过500")
    val reasonDetail: String,

    /** 同一 SKU 只能出现一行。 */
    @field:NotEmpty(message = "调账明细不能为空")
    @field:Valid
    val items: List<PurchasePriceAdjustmentItemRequest>,
)

/**
 * 调账明细行。金额与数量符号由调账类型决定：
 * - `RED_REVERSAL`：adjustQty 为负且绝对值不超过该 SKU 收货量，deltaAmount / deltaCostBase 为负；
 * - `BLUE_DEDUCTION`：adjustQty = 0，deltaAmount / deltaCostBase 为负；
 * - `BLUE_SUPPLEMENT`：adjustQty = 0，deltaAmount / deltaCostBase 为正。
 */
data class PurchasePriceAdjustmentItemRequest(
    @field:NotBlank(message = "SKU编码不能为空")
    @field:Size(max = 64, message = "SKU编码长度不能超过64")
    val skuCode: String,

    @field:NotNull(message = "数量调整不能为空")
    val adjustQty: Int = 0,

    val deltaUnitPrice: BigDecimal? = null,

    /** 原币含税调账额。 */
    @field:NotNull(message = "原币调账额不能为空")
    val deltaAmount: BigDecimal,

    /** 本位币未税存货成本调账额。 */
    @field:NotNull(message = "本位币成本调账额不能为空")
    val deltaCostBase: BigDecimal,
)

data class PurchasePriceAdjustmentResponse(
    val id: Long?,
    val adjustmentCode: String,
    val purchaseOrderCode: String,
    val receiveOrderCode: String,
    val warehouseCode: String,
    val adjustmentType: CostAdjustmentType,
    val snapshotMode: CostAdjustmentMode,
    val adjustSettlement: Boolean,
    val currencyCode: String,
    val exchangeRate: BigDecimal,
    /** 原币含税调账额合计。 */
    val totalDeltaAmount: BigDecimal,
    /** 本位币未税存货成本调账额合计。 */
    val totalDeltaCostBase: BigDecimal,
    val reasonCode: String,
    val reasonDetail: String,
    val status: PurchasePriceAdjustmentStatus,
    val operatorId: String?,
    val postedAt: LocalDateTime?,
    val items: List<PurchasePriceAdjustmentItemResponse>,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class PurchasePriceAdjustmentItemResponse(
    val skuCode: String,
    /** 关联收货单上该 SKU 的收货数量。 */
    val originalQty: Int,
    val adjustQty: Int,
    val deltaUnitPrice: BigDecimal?,
    val deltaAmount: BigDecimal,
    val deltaCostBase: BigDecimal,
)
