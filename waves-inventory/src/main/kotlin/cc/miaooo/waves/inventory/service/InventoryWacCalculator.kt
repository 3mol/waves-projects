package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 存货移动加权平均（Moving Weighted Average）纯数学计算器。
 *
 * 金额精度统一为 4 位小数（[AMOUNT_SCALE]），单位成本精度统一为 6 位小数（[UNIT_COST_SCALE]），
 * 舍入模式统一为 [RoundingMode.HALF_UP]。
 */
object InventoryWacCalculator {

    const val AMOUNT_SCALE = 4
    const val UNIT_COST_SCALE = 6

    val ZERO_AMOUNT: BigDecimal = BigDecimal.ZERO.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP)
    val ZERO_UNIT_COST: BigDecimal = BigDecimal.ZERO.setScale(UNIT_COST_SCALE, RoundingMode.HALF_UP)

    data class CostState(
        val qty: Int,
        val totalCostBase: BigDecimal,
        val unitCost: BigDecimal,
    )

    data class WacResult(
        val qtyAfter: Int,
        val totalCostAfter: BigDecimal,
        val unitCostAfter: BigDecimal,
        val costDeltaBase: BigDecimal,
        val unitCostApplied: BigDecimal,
        val varianceAmountBase: BigDecimal = ZERO_AMOUNT,
    )

    data class FreightAllocationItem(
        val skuCode: String,
        val quantity: Int,
        val goodsCostBase: BigDecimal,
    )

    data class ProspectiveAdjustmentResult(
        val qtyAfter: Int,
        val totalCostAfter: BigDecimal,
        val unitCostAfter: BigDecimal,
        val absorbedCostBase: BigDecimal,
        val soldPortionVarianceBase: BigDecimal = ZERO_AMOUNT,
        val negativeFloorVarianceBase: BigDecimal = ZERO_AMOUNT,
        val zeroStockVarianceBase: BigDecimal = ZERO_AMOUNT,
    ) {
        val totalVarianceBase: BigDecimal
            get() = roundAmount(
                soldPortionVarianceBase
                    .add(negativeFloorVarianceBase)
                    .add(zeroStockVarianceBase),
            )
    }

    /**
     * 当期即时重算模式（PROSPECTIVE_CURRENT）下的红冲/蓝减/蓝补/重估纯数学演算：
     * - 零库存（Q0 <= 0）：严禁出现「0 件挂非零金额」，全额记入 `zeroStockVarianceBase`。
     * - `PROPORTIONAL_ON_HAND`（关联原入库批次且 `originalBatchQty > 0`）：
     *   按 `alpha = min(1, Q0 / Q_orig)` 吸收在库留存比例，其余记入 `soldPortionVarianceBase`；
     *   再执行防负成本触底保护（超出额记入 `negativeFloorVarianceBase`）。
     * - `ABSORB_ALL_WITH_FLOOR`（或未传 `originalBatchQty`）：
     *   全额吸收，触底超出额记入 `negativeFloorVarianceBase`。
     *
     * 严格不变量：`absorbedCostBase + totalVarianceBase == round_4(deltaCostBase)`。
     */
    fun calculateProspectiveAdjustment(
        state: CostState,
        deltaQty: Int,
        deltaCostBase: BigDecimal,
        strategy: CostSnapshotAllocationStrategy,
        originalBatchQty: Int? = null,
    ): ProspectiveAdjustmentResult {
        val q0 = state.qty
        val c0 = roundAmount(state.totalCostBase)
        val p0 = roundUnitCost(state.unitCost)
        val dC = roundAmount(deltaCostBase)

        if (q0 <= 0) {
            val q1 = (q0 + deltaQty).coerceAtLeast(0)
            if (q1 == 0) {
                return ProspectiveAdjustmentResult(
                    qtyAfter = 0,
                    totalCostAfter = ZERO_AMOUNT,
                    unitCostAfter = p0,
                    absorbedCostBase = ZERO_AMOUNT,
                    zeroStockVarianceBase = dC,
                )
            }
            val safeTotal = dC.max(BigDecimal.ZERO)
            val floorVar = roundAmount(dC.subtract(safeTotal))
            return ProspectiveAdjustmentResult(
                qtyAfter = q1,
                totalCostAfter = roundAmount(safeTotal),
                unitCostAfter = roundUnitCost(
                    safeTotal.divide(BigDecimal.valueOf(q1.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
                ),
                absorbedCostBase = roundAmount(safeTotal),
                negativeFloorVarianceBase = floorVar,
            )
        }

        val (dCRaw, soldVar) = if (
            strategy == CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND &&
            originalBatchQty != null &&
            originalBatchQty > 0
        ) {
            val effectiveQty = q0.coerceAtMost(originalBatchQty)
            val raw = roundAmount(
                dC.multiply(BigDecimal.valueOf(effectiveQty.toLong()))
                    .divide(BigDecimal.valueOf(originalBatchQty.toLong()), AMOUNT_SCALE, RoundingMode.HALF_UP),
            )
            raw to roundAmount(dC.subtract(raw))
        } else {
            dC to ZERO_AMOUNT
        }

        val q1 = (q0 + deltaQty).coerceAtLeast(0)
        if (q1 == 0) {
            val absorbed = c0.negate()
            val floorVar = roundAmount(dCRaw.subtract(absorbed))
            return ProspectiveAdjustmentResult(
                qtyAfter = 0,
                totalCostAfter = ZERO_AMOUNT,
                unitCostAfter = p0,
                absorbedCostBase = roundAmount(absorbed),
                soldPortionVarianceBase = soldVar,
                negativeFloorVarianceBase = floorVar,
            )
        }

        val tentativeTotal = roundAmount(c0.add(dCRaw))
        return if (tentativeTotal < BigDecimal.ZERO) {
            val absorbed = c0.negate()
            val floorVar = roundAmount(dCRaw.subtract(absorbed))
            ProspectiveAdjustmentResult(
                qtyAfter = q1,
                totalCostAfter = ZERO_AMOUNT,
                unitCostAfter = ZERO_UNIT_COST,
                absorbedCostBase = roundAmount(absorbed),
                soldPortionVarianceBase = soldVar,
                negativeFloorVarianceBase = floorVar,
            )
        } else {
            ProspectiveAdjustmentResult(
                qtyAfter = q1,
                totalCostAfter = tentativeTotal,
                unitCostAfter = roundUnitCost(
                    tentativeTotal.divide(BigDecimal.valueOf(q1.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
                ),
                absorbedCostBase = dCRaw,
                soldPortionVarianceBase = soldVar,
            )
        }
    }

    fun roundAmount(value: BigDecimal): BigDecimal = value.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP)

    fun roundUnitCost(value: BigDecimal): BigDecimal = value.setScale(UNIT_COST_SCALE, RoundingMode.HALF_UP)

    /**
     * 入库（采购入库 / 调拨入库 / 销退入库 / 盘盈入库）：
     * Q1 = Q0 + q, C1 = C0 + cIn, P1 = round_6(C1 / Q1)
     */
    fun applyInbound(state: CostState, qty: Int, costInBase: BigDecimal): WacResult {
        require(qty > 0) { "Inbound quantity must be positive: $qty" }
        val cIn = roundAmount(costInBase)
        val q1 = state.qty + qty
        val c1 = roundAmount(state.totalCostBase.add(cIn))
        val p1 = if (q1 > 0) roundUnitCost(c1.divide(BigDecimal.valueOf(q1.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP)) else ZERO_UNIT_COST
        val appliedUnit = roundUnitCost(cIn.divide(BigDecimal.valueOf(qty.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP))
        return WacResult(
            qtyAfter = q1,
            totalCostAfter = c1,
            unitCostAfter = p1,
            costDeltaBase = cIn,
            unitCostApplied = appliedUnit,
        )
    }

    /**
     * 出库（销售出库 / 调拨出库 / 盘亏出库）：
     * - Q1 > 0: cOut = round_4(P0 * q), C1 = C0 - cOut, P1 = round_6(C1 / Q1)
     * - Q1 == 0（清仓）: 强制 cOut = C0, C1 = 0 消除尾差，P1 保留 P0 作为参考均价
     * - 若 C0 - cOut < 0: 触底保护 C1 = 0, cOut = C0
     */
    fun applyOutbound(state: CostState, qty: Int): WacResult {
        require(qty > 0) { "Outbound quantity must be positive: $qty" }
        val q1 = (state.qty - qty).coerceAtLeast(0)
        val c0 = roundAmount(state.totalCostBase)
        val p0 = roundUnitCost(state.unitCost)

        if (q1 == 0) {
            val appliedUnit = roundUnitCost(
                c0.divide(BigDecimal.valueOf(qty.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
            )
            return WacResult(
                qtyAfter = 0,
                totalCostAfter = ZERO_AMOUNT,
                unitCostAfter = p0,
                costDeltaBase = c0.negate(),
                unitCostApplied = appliedUnit,
            )
        }

        val rawOut = roundAmount(p0.multiply(BigDecimal.valueOf(qty.toLong())))
        val cOut = if (rawOut > c0) c0 else rawOut
        val c1 = roundAmount(c0.subtract(cOut))
        val p1 = roundUnitCost(c1.divide(BigDecimal.valueOf(q1.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP))
        val appliedUnit = roundUnitCost(
            cOut.divide(BigDecimal.valueOf(qty.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
        )
        return WacResult(
            qtyAfter = q1,
            totalCostAfter = c1,
            unitCostAfter = p1,
            costDeltaBase = cOut.negate(),
            unitCostApplied = appliedUnit,
        )
    }

    /**
     * 采购退货出库：
     * - 冲减退货本位币未税额 cRet
     * - Q1 == 0: 强制 C1 = 0，差额 (C0 - cRet) 记入 variance（负值表示退货额大于结存，正值表示结存残留）
     * - Q1 > 0 且 C0 - cRet < 0: 触底保护 C1 = 0，P1 = 0，缺口 (C0 - cRet) 记入 variance
     */
    fun applyPurchaseReturn(state: CostState, qty: Int, returnCostBase: BigDecimal): WacResult {
        require(qty > 0) { "Purchase return quantity must be positive: $qty" }
        val q1 = (state.qty - qty).coerceAtLeast(0)
        val c0 = roundAmount(state.totalCostBase)
        val cRet = roundAmount(returnCostBase)
        val p0 = roundUnitCost(state.unitCost)
        val tentative = roundAmount(c0.subtract(cRet))

        return if (q1 == 0) {
            val appliedUnit = roundUnitCost(
                c0.divide(BigDecimal.valueOf(qty.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
            )
            val variance = roundAmount(cRet.subtract(c0))
            WacResult(
                qtyAfter = 0,
                totalCostAfter = ZERO_AMOUNT,
                unitCostAfter = p0,
                costDeltaBase = c0.negate(),
                unitCostApplied = appliedUnit,
                varianceAmountBase = variance,
            )
        } else if (tentative < BigDecimal.ZERO) {
            val appliedUnit = roundUnitCost(
                c0.divide(BigDecimal.valueOf(qty.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
            )
            val variance = roundAmount(cRet.subtract(c0))
            WacResult(
                qtyAfter = q1,
                totalCostAfter = ZERO_AMOUNT,
                unitCostAfter = ZERO_UNIT_COST,
                costDeltaBase = c0.negate(),
                unitCostApplied = appliedUnit,
                varianceAmountBase = variance,
            )
        } else {
            val p1 = roundUnitCost(
                tentative.divide(BigDecimal.valueOf(q1.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
            )
            val appliedUnit = roundUnitCost(
                cRet.divide(BigDecimal.valueOf(qty.toLong()), UNIT_COST_SCALE, RoundingMode.HALF_UP),
            )
            WacResult(
                qtyAfter = q1,
                totalCostAfter = tentative,
                unitCostAfter = p1,
                costDeltaBase = cRet.negate(),
                unitCostApplied = appliedUnit,
                varianceAmountBase = ZERO_AMOUNT,
            )
        }
    }

    /**
     * 头程运费零尾差分配：
     * 优先按在途货值比例分摊；若总货值为 0，则回退按数量比例分摊；
     * 末行吸收尾差，严格保证 sum(allocated) == round_4(totalFreightBase)。
     */
    fun allocateFreight(
        totalFreightBase: BigDecimal,
        items: List<FreightAllocationItem>,
    ): Map<String, BigDecimal> {
        if (items.isEmpty()) return emptyMap()
        val total = roundAmount(totalFreightBase)
        if (total.signum() == 0) {
            return items.associate { it.skuCode to ZERO_AMOUNT }
        }
        val totalValue = items.fold(BigDecimal.ZERO) { acc, it -> acc.add(it.goodsCostBase.max(BigDecimal.ZERO)) }
        val useValue = totalValue.signum() > 0
        val totalWeight = if (useValue) {
            totalValue
        } else {
            items.fold(BigDecimal.ZERO) { acc, it -> acc.add(BigDecimal.valueOf(it.quantity.toLong().coerceAtLeast(0))) }
        }
        if (totalWeight.signum() <= 0) {
            return items.associate { it.skuCode to ZERO_AMOUNT }
        }
        val result = linkedMapOf<String, BigDecimal>()
        var allocatedSum = ZERO_AMOUNT
        items.forEachIndexed { index, item ->
            val alloc = if (index == items.lastIndex) {
                roundAmount(total.subtract(allocatedSum))
            } else {
                val weight = if (useValue) {
                    item.goodsCostBase.max(BigDecimal.ZERO)
                } else {
                    BigDecimal.valueOf(item.quantity.toLong().coerceAtLeast(0))
                }
                roundAmount(
                    total.multiply(weight).divide(totalWeight, AMOUNT_SCALE, RoundingMode.HALF_UP),
                )
            }
            allocatedSum = allocatedSum.add(alloc)
            result[item.skuCode] = alloc
        }
        return result
    }
}
