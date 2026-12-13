package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import java.math.BigDecimal

/** 收货行及其对应的采购单行：确认收货时在入口处一次解析好，供校验、成本固化与采购单推进共用。 */
class ReceiveLineSource(
    val item: ReceiveOrderItem,
    val purchaseOrder: PurchaseOrder,
    val poItem: PurchaseOrderItem,
)

/** 采购单行的定位键：采购单编码 + SKU。 */
private data class PoLineKey(val purchaseOrderCode: String, val skuCode: String)

/**
 * 同一采购单行此前（其他已确认收货单上）已入账的到仓成本累计，
 * 是收货满收时做尾差吸收的扣减基数。
 */
class ReceivedCostLedger private constructor(private val landedTotals: Map<PoLineKey, BigDecimal>) {

    fun landedTotalBefore(purchaseOrderCode: String, skuCode: String): BigDecimal =
        landedTotals[PoLineKey(purchaseOrderCode, skuCode)] ?: PurchaseCostCalculator.ZERO_AMOUNT

    companion object {
        /** 由已确认收货单（不含正在确认的这一张）构建：按采购单行累加其 `totalCostBase`。 */
        fun of(confirmedReceiveOrders: List<ReceiveOrder>): ReceivedCostLedger {
            val totals = HashMap<PoLineKey, BigDecimal>()
            for (receiveOrder in confirmedReceiveOrders) {
                for (item in receiveOrder.items) {
                    totals.merge(
                        PoLineKey(item.purchaseOrderCode, item.skuCode),
                        item.totalCostBase,
                        BigDecimal::add,
                    )
                }
            }
            return ReceivedCostLedger(totals)
        }
    }
}

/** 单个收货行固化后的到仓成本（本位币）与本次收货的原币结算金额构成。 */
class ReceiveLineCost(
    val item: ReceiveOrderItem,
    val unitGoodsCostBase: BigDecimal,
    val unitExtraCostBase: BigDecimal,
    val unitLandedCostBase: BigDecimal,
    val totalCostBase: BigDecimal,
    val currency: PurchaseCurrency,

    /** 本次收货该行的原币含税金额。 */
    val settlementGross: BigDecimal,

    /** 本次收货该行的原币税额。 */
    val settlementTax: BigDecimal,
)

/** 本次入库按 SKU 汇总的成本行，透传给库存入库单。 */
class InboundCostLine(
    val skuCode: String,
    val quantity: Int,
    val unitCostBase: BigDecimal,
    val totalCostBase: BigDecimal,
    val currency: PurchaseCurrency,
)

/** 收货确认的到仓成本计划（值对象）：纯计算结果，实体写入由服务层在入库成功后执行。 */
class ReceiveCostPlan(
    /** 本次收货统一的币种快照（跨采购单已校验一致）。 */
    val currency: PurchaseCurrency,
    val lines: List<ReceiveLineCost>,
    val inboundLines: List<InboundCostLine>,
) {

    /** 本次收货的应付原币含税总额 = Σ 行含税金额。 */
    val settlementAmount: BigDecimal = PurchaseCostCalculator.roundAmount(
        lines.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, line -> acc.add(line.settlementGross) },
    )

    /** 本次收货的原币税额合计。 */
    val settlementTaxAmount: BigDecimal = PurchaseCostCalculator.roundAmount(
        lines.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, line -> acc.add(line.settlementTax) },
    )
}

/**
 * 收货到仓成本固化计划（纯函数，不访问数据库与远程服务）。
 *
 * 每行取采购单行当前成本：
 * - 单位货款成本 = 采购单行未税单价 × 锁定汇率；
 * - 单位附加费 = 该行分摊到的采购单行已分摊附加费 / 数量；
 * - 尾差吸收：采购单行被最后一次收货收满时，本行总成本 = 采购单行（货款 + 附加费）本位币总额 − 此前各收货行已入账成本，
 *   保证整行收满后各收货行成本之和与采购单行到仓总成本精确相等，部分收货的累计舍入不产生尾差。
 */
object ReceiveCostPlanner {

    fun plan(sources: List<ReceiveLineSource>, ledger: ReceivedCostLedger): ReceiveCostPlan {
        val currency = singleCurrency(sources)
        // 同一张收货单内同一采购单行出现多行时，成本与已收量按行先后顺序连续累计
        val landedInThisOrder = HashMap<PoLineKey, BigDecimal>()
        val receivedInThisOrder = HashMap<PoLineKey, Int>()
        val lines = ArrayList<ReceiveLineCost>(sources.size)
        for (source in sources) {
            val key = PoLineKey(source.purchaseOrder.purchaseOrderCode, source.poItem.skuCode)
            val landedBeforeInOrder = landedInThisOrder[key] ?: PurchaseCostCalculator.ZERO_AMOUNT
            val receivedBeforeInOrder = receivedInThisOrder[key] ?: 0
            val landedBefore = ledger.landedTotalBefore(key.purchaseOrderCode, key.skuCode).add(landedBeforeInOrder)
            val receivedBefore = source.poItem.receivedQuantity + receivedBeforeInOrder
            val line = planLine(source, currency, landedBefore, receivedBefore)
            landedInThisOrder[key] = landedBeforeInOrder.add(line.totalCostBase)
            receivedInThisOrder[key] = receivedBeforeInOrder + source.item.quantity
            lines += line
        }
        return ReceiveCostPlan(currency, lines, aggregateInboundLines(lines, currency))
    }

    private fun planLine(
        source: ReceiveLineSource,
        currency: PurchaseCurrency,
        landedBefore: BigDecimal,
        receivedBefore: Int,
    ): ReceiveLineCost {
        val poItem = source.poItem
        val quantity = source.item.quantity
        val unitGoodsCostBase = poItem.unitGoodsCostBase(currency.exchangeRate)
        val goodsCost = PurchaseCostCalculator.roundAmount(unitGoodsCostBase.multiply(BigDecimal(quantity)))
        // 最后一笔把采购单行收满（含超额收满的兜底）时吞掉此前各笔的尾差；非最后一笔按数量比例分摊附加费
        val isFinalReceipt = receivedBefore + quantity >= poItem.quantity
        val totalCostBase = if (isFinalReceipt) {
            poItem.goodsAmountBase(currency.exchangeRate)
                .add(poItem.allocatedExtraCostBase)
                .subtract(landedBefore)
        } else {
            goodsCost.add(
                PurchaseCostCalculator.divideAmount(
                    poItem.allocatedExtraCostBase.multiply(BigDecimal(quantity)),
                    BigDecimal(poItem.quantity),
                ),
            )
        }
        val unitExtraCostBase = PurchaseCostCalculator.divideUnitCost(totalCostBase.subtract(goodsCost), BigDecimal(quantity))
        val taxed = PurchaseCostCalculator.taxLine(
            poItem.unitPrice,
            quantity,
            source.purchaseOrder.taxIncluded,
            source.purchaseOrder.taxRate,
        )
        return ReceiveLineCost(
            item = source.item,
            unitGoodsCostBase = unitGoodsCostBase,
            unitExtraCostBase = unitExtraCostBase,
            unitLandedCostBase = unitGoodsCostBase.add(unitExtraCostBase),
            totalCostBase = PurchaseCostCalculator.roundAmount(totalCostBase),
            currency = currency,
            settlementGross = taxed.lineGross,
            settlementTax = taxed.lineTax,
        )
    }

    /** 入库单按 SKU 汇总：同一 SKU 来自多张采购单时按数量加权汇聚成本。 */
    private fun aggregateInboundLines(lines: List<ReceiveLineCost>, currency: PurchaseCurrency): List<InboundCostLine> {
        val inboundLines = ArrayList<InboundCostLine>()
        for (skuCode in lines.map { it.item.skuCode }.distinct()) {
            val skuLines = lines.filter { it.item.skuCode == skuCode }
            val quantity = skuLines.sumOf { it.item.quantity }
            val totalCostBase = PurchaseCostCalculator.roundAmount(
                skuLines.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, line -> acc.add(line.totalCostBase) },
            )
            inboundLines += InboundCostLine(
                skuCode = skuCode,
                quantity = quantity,
                unitCostBase = PurchaseCostCalculator.divideUnitCost(totalCostBase, BigDecimal(quantity)),
                totalCostBase = totalCostBase,
                currency = currency,
            )
        }
        return inboundLines
    }

    /**
     * 同一张收货单关联多张采购单时，币种与锁定汇率必须完全一致：
     * 收货只生成一条原币结算明细、一张入库单，跨币种混收会导致结算与成本口径冲突。
     */
    private fun singleCurrency(sources: List<ReceiveLineSource>): PurchaseCurrency {
        val currencies = sources
            .map { PurchaseCurrency(it.purchaseOrder.currencyCode, it.purchaseOrder.exchangeRate) }
            .distinct()
        val currency = currencies.firstOrNull()
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "收货单没有可确认的明细")
        if (currencies.size > 1) {
            throw BusinessException(
                BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID,
                "同一收货单关联的采购单币种或汇率不一致，无法合并收货: " +
                    currencies.joinToString(", ") { "${it.code}@${it.exchangeRate}" },
            )
        }
        return currency
    }
}
