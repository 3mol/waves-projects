package cc.miaooo.waves.common.enum

/**
 * 当期即时重算模式（`CostAdjustmentMode.PROSPECTIVE_CURRENT`）下，
 * 调账金额改写当前存货价格快照的子策略（见 docs/phase3-step3-finance-settlement-plan.md §4.3 B-1）。
 */
enum class CostSnapshotAllocationStrategy(val description: String) {
    PROPORTIONAL_ON_HAND("按在库留存比例分摊，已出库部分转入成本差异台账"),
    ABSORB_ALL_WITH_FLOOR("全额消化并零值触底，超额部分转入成本差异台账"),
}
