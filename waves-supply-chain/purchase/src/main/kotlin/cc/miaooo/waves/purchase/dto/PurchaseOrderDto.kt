package cc.miaooo.waves.purchase.dto

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.purchase.entity.DEFAULT_CURRENCY_CODE
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.LocalDateTime

/** 采购单成本口径入参（新建与编辑共用）：决定原币金额构成与到仓单位成本的字段。 */
interface PurchaseOrderCostInput {
    val items: List<PurchaseOrderItemRequest>
    val currencyCode: String
    val exchangeRate: BigDecimal?
    val taxIncluded: Boolean
    val taxRate: BigDecimal
}

data class CreatePurchaseOrderRequest(
    @field:NotBlank(message = "采购单编码不能为空")
    val purchaseOrderCode: String,

    @field:NotBlank(message = "供应商编码不能为空")
    val supplierCode: String,

    @field:NotEmpty(message = "采购单项不能为空")
    @field:Valid
    override val items: List<PurchaseOrderItemRequest>,

    // —— 阶段 3 第 3 站多币种（均可选，缺省表现与老接口一致）——

    /** 原币币种代码（去空白转大写后须命中 CURRENCY 字典），默认本位币 CNY。 */
    @field:Size(max = 16, message = "币种代码长度不能超过16")
    override val currencyCode: String = DEFAULT_CURRENCY_CODE,

    /** 采购单原币到本位币的汇率快照；外币未传时按当日解析基础数据汇率，本位币未传时锁定 1。 */
    override val exchangeRate: BigDecimal? = null,

    /** 单价口径：true 表示 items.unitPrice 为含税单价，false（默认）为未税单价。 */
    override val taxIncluded: Boolean = false,

    /** 税率，如 0.1300 表示 13%。 */
    @field:DecimalMin(value = "0", message = "税率不能为负数")
    override val taxRate: BigDecimal = BigDecimal.ZERO,
) : PurchaseOrderCostInput

data class UpdatePurchaseOrderRequest(
    @field:NotBlank(message = "供应商编码不能为空")
    val supplierCode: String,

    @field:NotEmpty(message = "采购单项不能为空")
    @field:Valid
    override val items: List<PurchaseOrderItemRequest>,

    /** 含义同 [CreatePurchaseOrderRequest]，仅 DRAFT 状态可改。 */
    @field:Size(max = 16, message = "币种代码长度不能超过16")
    override val currencyCode: String = DEFAULT_CURRENCY_CODE,

    override val exchangeRate: BigDecimal? = null,

    override val taxIncluded: Boolean = false,

    @field:DecimalMin(value = "0", message = "税率不能为负数")
    override val taxRate: BigDecimal = BigDecimal.ZERO,
) : PurchaseOrderCostInput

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
    /** 应付原币含税总额 = Σ 行含税总额。 */
    val totalAmount: BigDecimal,
    val items: List<PurchaseOrderItemResponse>,
    // —— 阶段 3 第 3 站多币种与成本构成：新字段追加在末尾并带默认值 ——
    val currencyCode: String = DEFAULT_CURRENCY_CODE,
    val exchangeRate: BigDecimal = BigDecimal.ONE,
    val taxIncluded: Boolean = false,
    val taxRate: BigDecimal = BigDecimal.ZERO,
    /** 未税货款总额（原币）。 */
    val goodsAmountExclTax: BigDecimal = BigDecimal.ZERO,
    /** 税额合计（原币）。 */
    val taxAmount: BigDecimal = BigDecimal.ZERO,
    /** 已过账可资本化附加费合计（本位币）。 */
    val extraCostTotalBase: BigDecimal = BigDecimal.ZERO,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class PurchaseOrderItemResponse(
    val skuCode: String,
    val quantity: Int,
    /** 录入单价（原币，含税或未税取决于采购单的 taxIncluded）。 */
    val unitPrice: BigDecimal,
    val receivedQuantity: Int,
    val unitPriceExclTax: BigDecimal = BigDecimal.ZERO,
    val unitTaxAmount: BigDecimal = BigDecimal.ZERO,
    /** 已分摊到本行的可资本化附加费合计（本位币，整行数量口径）。 */
    val allocatedExtraCostBase: BigDecimal = BigDecimal.ZERO,
    /** 到仓单位成本（本位币未税）。 */
    val landedUnitCostBase: BigDecimal = BigDecimal.ZERO,
)
