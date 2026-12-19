package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.purchase.entity.ReturnItem
import cc.miaooo.waves.purchase.entity.DEFAULT_CURRENCY_CODE
import cc.miaooo.waves.purchase.entity.IDENTITY_EXCHANGE_RATE
import java.math.BigDecimal

/** 退货单行成本（值对象）：本位币未税退货单价与本次退货的原币金额构成。 */
class ReturnLineCost(
    val item: ReturnItem,

    /** 本位币未税退货单价：退货单价按采购单含税口径剔除可抵扣税后乘锁定汇率。 */
    val unitCostBase: BigDecimal,

    /** 本行退货的原币含税金额。 */
    val settlementGross: BigDecimal,

    /** 本行退货的原币税额。 */
    val settlementTax: BigDecimal,
)

/** 退货确认的成本与结算口径计划（值对象）。 */
class ReturnCostPlan(
    val currency: PurchaseCurrency,
    val lines: List<ReturnLineCost>,
) {

    /** 退货冲抵的原币含税总额 = Σ 行含税金额。 */
    val settlementAmount: BigDecimal = PurchaseCostCalculator.roundAmount(
        lines.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, line -> acc.add(line.settlementGross) },
    )

    /** 退货冲抵的原币税额合计。 */
    val settlementTaxAmount: BigDecimal = PurchaseCostCalculator.roundAmount(
        lines.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, line -> acc.add(line.settlementTax) },
    )
}

/** 退货成本计划（纯函数，不访问数据库与远程服务）。 */
object ReturnCostPlanner {

    /** 未关联采购单的退货默认口径：人民币、汇率 1、未税、零税率。 */
    val DEFAULT_CURRENCY = PurchaseCurrency(DEFAULT_CURRENCY_CODE, IDENTITY_EXCHANGE_RATE)

    fun plan(
        items: List<ReturnItem>,
        currency: PurchaseCurrency,
        taxIncluded: Boolean,
        taxRate: BigDecimal,
    ): ReturnCostPlan = ReturnCostPlan(
        currency = currency,
        lines = items.map { item ->
            val taxed = PurchaseCostCalculator.taxLine(item.unitPrice, item.quantity, taxIncluded, taxRate)
            ReturnLineCost(
                item = item,
                unitCostBase = PurchaseCostCalculator.roundUnitCost(
                    taxed.unitPriceExclTax.multiply(currency.exchangeRate),
                ),
                settlementGross = taxed.lineGross,
                settlementTax = taxed.lineTax,
            )
        },
    )
}
