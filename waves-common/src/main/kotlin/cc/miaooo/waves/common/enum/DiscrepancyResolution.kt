package cc.miaooo.waves.common.enum

/**
 * 对账差异核销方式（`reconciliation_discrepancy.resolution`）：
 * 三种方式均在 `waves-settlement` 本地闭环，不回写 `waves-purchase` 或 `waves-inventory`。
 */
enum class DiscrepancyResolution(val description: String) {
    ADJUST_SETTLEMENT("调增或调减本期结算：生成 MANUAL_ADJUSTMENT 结算明细"),
    DEFER_NEXT_PERIOD("挂账下期：差异留待下期对账继续跟踪"),
    REJECTED("驳回：维持我方原数并关闭争议"),
}
