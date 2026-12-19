package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.exception.BusinessException
import java.math.BigDecimal

/** 参与分摊的单据行（采购单行或收货单行）。 */
data class CostAllocationLine(
    val skuCode: String,
    val quantity: Int,

    /** 行未税货款（原币），`BY_AMOUNT` 的权重来源。 */
    val amountExclTax: BigDecimal,

    /** 自定义权重，仅 `BY_WEIGHT` 使用；其他分摊方法可为空。 */
    val weight: BigDecimal? = null,
)

/** 单个 SKU 的分摊结果：各行的 [allocatedAmountBase] 之和严格等于被分摊总额。 */
data class CostAllocation(
    val skuCode: String,

    /** 实际采用的权重基数：按金额为行未税货款、按数量为行数量、按权重为自定义权重。 */
    val weightBasis: BigDecimal,

    val allocatedAmountBase: BigDecimal,
)

/**
 * 采购附加费用分摊纯函数（零尾差）。
 *
 * 前 n-1 行取 `round_4(总额 × w_i / Σw)`，最后一行取 `总额 - 前 n-1 行之和`，
 * 因此无论总额为正（过账）还是为负（红冲），恒有 `Σ alloc_i == amountBase`。
 */
object PurchaseCostAllocator {

    /**
     * 把本位币金额 [amountBase] 按 [allocationMethod] 摊到 [lines]。
     * 行集合为空、任一权重为负或缺失、总权重非正时抛 `PURCHASE_PRICE_ADJUSTMENT_INVALID (4020)`。
     */
    fun allocate(
        amountBase: BigDecimal,
        allocationMethod: CostAllocationMethod,
        lines: List<CostAllocationLine>,
    ): List<CostAllocation> {
        if (lines.isEmpty()) {
            throw invalid("分摊行不能为空")
        }
        val weights = lines.map { line -> weightOf(line, allocationMethod) }
        val totalWeight = weights.reduce(BigDecimal::add)
        if (totalWeight.signum() <= 0) {
            throw invalid(
                when (allocationMethod) {
                    CostAllocationMethod.BY_AMOUNT -> "按金额分摊要求存在正的未税货款，请改用按数量分摊"
                    CostAllocationMethod.BY_QUANTITY -> "按数量分摊要求行数量大于 0"
                    CostAllocationMethod.BY_WEIGHT -> "按权重分摊要求权重合计大于 0"
                },
            )
        }

        val total = PurchaseCostCalculator.roundAmount(amountBase)
        val allocations = ArrayList<CostAllocation>(lines.size)
        var allocatedSum = PurchaseCostCalculator.ZERO_AMOUNT
        for (index in lines.indices) {
            // 末行吞掉前面各行四舍五入产生的尾差，保证各行之和恒等于总额
            val allocated = if (index == lines.lastIndex) {
                total.subtract(allocatedSum)
            } else {
                PurchaseCostCalculator.divideAmount(total.multiply(weights[index]), totalWeight)
            }
            allocatedSum = allocatedSum.add(allocated)
            allocations += CostAllocation(
                skuCode = lines[index].skuCode,
                weightBasis = PurchaseCostCalculator.roundAmount(weights[index]),
                allocatedAmountBase = allocated,
            )
        }
        return allocations
    }

    private fun weightOf(line: CostAllocationLine, allocationMethod: CostAllocationMethod): BigDecimal {
        val weight = when (allocationMethod) {
            CostAllocationMethod.BY_AMOUNT -> line.amountExclTax
            CostAllocationMethod.BY_QUANTITY -> BigDecimal(line.quantity)
            CostAllocationMethod.BY_WEIGHT -> {
                val custom = line.weight
                // 自定义权重必须是明确的正数：缺失或 0 都无法表达「该 SKU 承担多少比例」
                if (custom == null || custom.signum() <= 0) {
                    throw invalid("按权重分摊要求每行提供大于 0 的权重: SKU=${line.skuCode}, weight=$custom")
                }
                custom
            }
        }
        if (weight.signum() < 0) {
            throw invalid("分摊权重不能为负: SKU=${line.skuCode}, weight=$weight")
        }
        return weight
    }

    private fun invalid(message: String) =
        BusinessException(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID, message)
}
