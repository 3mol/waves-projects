package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import java.math.BigDecimal

/**
 * 采购单行成本构成（值对象）：由录入单价按含税/未税口径精确换算得到。
 * 行未税货款折本位币后的口径即存货成本的计税口径（可抵扣进项税不计入存货成本）。
 */
data class PricedPurchaseLine(
    val skuCode: String,
    val quantity: Int,

    /** 录入单价（原币，含税或未税取决于采购单的 taxIncluded）。 */
    val unitPrice: BigDecimal,

    val currency: PurchaseCurrency,
    val taxed: TaxedPurchaseLine,
) {

    /** 重算到仓单位成本（本位币未税）。 */
    fun landedUnitCostBase(allocatedExtraCostBase: BigDecimal): BigDecimal =
        PurchaseCostCalculator.landedUnitCostBase(taxed.lineExclTax, currency.exchangeRate, allocatedExtraCostBase, quantity)

    /** 映射为全新的采购单行实体；尚未分摊附加费，到仓单位成本只含货款。 */
    fun toEntity(): PurchaseOrderItem = PurchaseOrderItem(skuCode, quantity, unitPrice).apply {
        unitPriceExclTax = taxed.unitPriceExclTax
        unitTaxAmount = taxed.unitTaxAmount
        landedUnitCostBase = this@PricedPurchaseLine.landedUnitCostBase(PurchaseCostCalculator.ZERO_AMOUNT)
    }
}

/**
 * 已完成校验与换算的采购单成本（值对象）：持有币种快照、税率与整单金额构成，
 * 负责自身到实体的映射，映射过程不访问数据库与远程服务。
 */
data class PurchaseOrderPricing(
    val currency: PurchaseCurrency,
    val taxIncluded: Boolean,
    val taxRate: BigDecimal,
    val lines: List<PricedPurchaseLine>,
) {

    /** 未税货款总额（原币）= Σ 行未税总额。 */
    val goodsAmountExclTax: BigDecimal = totalOf { it.taxed.lineExclTax }

    /** 税额合计（原币）= Σ 行税额。 */
    val taxAmount: BigDecimal = totalOf { it.taxed.lineTax }

    /** 应付原币含税总额 = Σ 行含税总额。 */
    val totalAmount: BigDecimal = totalOf { it.taxed.lineGross }

    private fun totalOf(pick: (PricedPurchaseLine) -> BigDecimal): BigDecimal =
        PurchaseCostCalculator.roundAmount(lines.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, line -> acc.add(pick(line)) })

    /** 把成本构成写入采购单实体（行集合整体替换为按当前录入生成的全新行）。 */
    fun applyTo(po: PurchaseOrder) {
        po.currencyCode = currency.code
        po.exchangeRate = currency.exchangeRate
        po.taxIncluded = taxIncluded
        po.taxRate = taxRate
        po.goodsAmountExclTax = goodsAmountExclTax
        po.taxAmount = taxAmount
        po.totalAmount = totalAmount
        po.items = lines.map { it.toEntity() }.toMutableList()
    }
}
