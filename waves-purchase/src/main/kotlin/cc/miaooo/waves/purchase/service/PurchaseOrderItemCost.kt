package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import java.math.BigDecimal

/**
 * 采购单行成本口径的派生计算（纯函数）：采购单行只持久化未税单价，
 * 整行金额与到仓单位成本在需要时按锁定汇率派生，保证各处口径一致。
 */

/** 行未税货款（原币，整行数量口径）。 */
fun PurchaseOrderItem.lineExclTaxAmount(): BigDecimal =
    PurchaseCostCalculator.roundAmount(unitPriceExclTax.multiply(BigDecimal(quantity)))

/** 行货款总额（本位币未税，整行数量口径）：收货满收时各行到仓成本之和必须对齐的基数。 */
fun PurchaseOrderItem.goodsAmountBase(exchangeRate: BigDecimal): BigDecimal =
    PurchaseCostCalculator.roundAmount(lineExclTaxAmount().multiply(exchangeRate))

/** 行单位货款成本（本位币未税）。 */
fun PurchaseOrderItem.unitGoodsCostBase(exchangeRate: BigDecimal): BigDecimal =
    PurchaseCostCalculator.roundUnitCost(unitPriceExclTax.multiply(exchangeRate))
