package cc.miaooo.waves.common.enum

/**
 * 存货成本调整类型：红冲蓝减对存货价格快照的四种调整原语
 * （见 docs/phase3-step3-finance-settlement-plan.md §4.3 A）。
 */
enum class CostAdjustmentType(val description: String) {
    RED_REVERSAL("红冲：冲销历史入库凭证的数量与金额"),
    BLUE_DEDUCTION("蓝减：仅调减存货金额，不减物理数量"),
    BLUE_SUPPLEMENT("蓝补：仅调增存货金额，不加物理数量"),
    MANUAL_REVALUATION("人工重估：直接指定目标单位成本或总成本"),
}
