package cc.miaooo.waves.common.enum

/**
 * 对账差异类型（`reconciliation_discrepancy.discrepancy_type`）：
 * 录入对方对账反馈时，我方与对方数据不一致的分类。
 */
enum class DiscrepancyType(val description: String) {
    PRICE_DIFF("价格差异"),
    QTY_DIFF("数量差异"),
    MISSING_ITEM("对方缺少的明细项"),
    EXTRA_ITEM("对方多出的明细项"),
    OTHER("其他差异"),
}
