package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import java.math.BigDecimal
import java.math.RoundingMode

/** 单据币种与锁定汇率快照：`exchangeRate` 表示 1 单位 [code] 兑换多少本位币，6 位小数。 */
data class PurchaseCurrency(
    val code: String,
    val exchangeRate: BigDecimal,
)

/** 采购行按含税/未税口径换算后的原币金额构成（金额 4 位小数、单价 4 位小数）。 */
data class TaxedPurchaseLine(
    /** 行含税总额。 */
    val lineGross: BigDecimal,

    /** 行未税总额：存货成本的计税口径。 */
    val lineExclTax: BigDecimal,

    /** 行税额：`lineGross - lineExclTax`（未税录入时为舍入后的近似值）。 */
    val lineTax: BigDecimal,

    /** 未税参考单价。 */
    val unitPriceExclTax: BigDecimal,

    /** 单位税额。 */
    val unitTaxAmount: BigDecimal,
)

/**
 * 采购成本口径的纯计算（无状态、不访问数据库与远程服务）。
 *
 * 统一口径（见 docs/phase3-step3-finance-settlement-plan.md §1.3）：
 * - 金额 4 位小数、单价 4 位小数、单位成本与汇率 6 位小数，一律 `RoundingMode.HALF_UP`；
 * - 入库前统一舍入到目标精度再落库，保证 PostgreSQL `NUMERIC(p, s)` 与内存实现落库值一致。
 */
object PurchaseCostCalculator {

    const val AMOUNT_SCALE = 4
    const val TAX_RATE_SCALE = 4
    const val RATE_SCALE = 6

    val ZERO_AMOUNT: BigDecimal = BigDecimal.ZERO.setScale(AMOUNT_SCALE)
    val ZERO_TAX_RATE: BigDecimal = BigDecimal.ZERO.setScale(TAX_RATE_SCALE)
    val ZERO_UNIT_COST: BigDecimal = BigDecimal.ZERO.setScale(RATE_SCALE)
    val IDENTITY_RATE: BigDecimal = BigDecimal.ONE.setScale(RATE_SCALE)

    /** 币种代码列宽（`currency_code VARCHAR(16)`）。 */
    private const val CURRENCY_CODE_MAX_LENGTH = 16

    fun roundAmount(value: BigDecimal): BigDecimal = value.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP)

    fun roundUnitCost(value: BigDecimal): BigDecimal = value.setScale(RATE_SCALE, RoundingMode.HALF_UP)

    /** 金额精度（4 位小数）的除法，HALF_UP。 */
    fun divideAmount(dividend: BigDecimal, divisor: BigDecimal): BigDecimal =
        dividend.divide(divisor, AMOUNT_SCALE, RoundingMode.HALF_UP)

    /** 单位成本精度（6 位小数，与汇率同精度）的除法，HALF_UP。 */
    fun divideUnitCost(dividend: BigDecimal, divisor: BigDecimal): BigDecimal =
        dividend.divide(divisor, RATE_SCALE, RoundingMode.HALF_UP)

    fun normalizeTaxRate(value: BigDecimal): BigDecimal = value.setScale(TAX_RATE_SCALE, RoundingMode.HALF_UP)

    /**
     * 采购行含税/未税精确换算：
     * - 含税录入（`taxIncluded = true`，[unitPrice] 为含税单价）：先算行含税总额，再整体剔除税额，
     *   保证 `lineExclTax + lineTax == lineGross` 严格成立；
     * - 未税录入（`taxIncluded = false`，兼容老数据 `taxRate = 0`）：[unitPrice] 即未税单价，税额按行未税总额计算。
     */
    fun taxLine(
        unitPrice: BigDecimal,
        quantity: Int,
        taxIncluded: Boolean,
        taxRate: BigDecimal,
    ): TaxedPurchaseLine {
        val qty = BigDecimal(quantity)
        if (taxIncluded) {
            val lineGross = roundAmount(unitPrice.multiply(qty))
            val lineExclTax = roundAmount(lineGross.divide(BigDecimal.ONE.add(taxRate), AMOUNT_SCALE, RoundingMode.HALF_UP))
            val lineTax = lineGross.subtract(lineExclTax)
            return TaxedPurchaseLine(
                lineGross = lineGross,
                lineExclTax = lineExclTax,
                lineTax = lineTax,
                unitPriceExclTax = roundAmount(lineExclTax.divide(qty, AMOUNT_SCALE, RoundingMode.HALF_UP)),
                unitTaxAmount = roundAmount(lineTax.divide(qty, AMOUNT_SCALE, RoundingMode.HALF_UP)),
            )
        }
        val lineExclTax = roundAmount(unitPrice.multiply(qty))
        val lineTax = roundAmount(lineExclTax.multiply(taxRate))
        return TaxedPurchaseLine(
            lineGross = lineExclTax.add(lineTax),
            lineExclTax = lineExclTax,
            lineTax = lineTax,
            unitPriceExclTax = roundAmount(unitPrice),
            unitTaxAmount = roundAmount(lineTax.divide(qty, AMOUNT_SCALE, RoundingMode.HALF_UP)),
        )
    }

    /**
     * 到仓单位成本（本位币）：`本位币未税货款 + 已分摊可资本化附加费` 摊到单位数量。
     * 采购可抵扣进项税不计入存货成本，因此只取未税口径。
     */
    fun landedUnitCostBase(
        lineExclTax: BigDecimal,
        exchangeRate: BigDecimal,
        allocatedExtraCostBase: BigDecimal,
        quantity: Int,
    ): BigDecimal = divideUnitCost(
        lineExclTax.multiply(exchangeRate).add(allocatedExtraCostBase),
        BigDecimal(quantity),
    )

    /**
     * 在已确认收货单行上累加一笔附加费增量（本位币，可正可负）。
     * 附加费只调金额不调数量：行总成本精确累加增量，单位附加费与到仓单位成本按累加后的整行附加费重算。
     */
    fun addExtraCost(line: ReceiveOrderItem, delta: BigDecimal) {
        val quantity = BigDecimal(line.quantity)
        val totalExtraCost = roundAmount(line.unitExtraCostBase.multiply(quantity)).add(delta)
        line.unitExtraCostBase = divideUnitCost(totalExtraCost, quantity)
        line.unitLandedCostBase = line.unitGoodsCostBase.add(line.unitExtraCostBase)
        line.totalCostBase = line.totalCostBase.add(delta)
    }

    /** 币种代码归一化：去首尾空白并转大写；空白或超出列宽视为非法（抛 [BusinessException.EXCHANGE_RATE_INVALID]）。 */
    fun normalizeCurrencyCode(raw: String): String {
        val code = raw.trim().uppercase()
        if (code.isEmpty()) {
            throw invalid("币种代码不能为空")
        }
        if (code.length > CURRENCY_CODE_MAX_LENGTH) {
            throw invalid("币种代码长度不能超过 $CURRENCY_CODE_MAX_LENGTH 个字符: $raw")
        }
        return code
    }

    private fun invalid(message: String) = BusinessException(BusinessException.EXCHANGE_RATE_INVALID, message)
}
