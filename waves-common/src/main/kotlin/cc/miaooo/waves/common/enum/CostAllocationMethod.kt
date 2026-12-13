package cc.miaooo.waves.common.enum

/**
 * 采购附加费用分摊方法（`purchase_cost_charge.allocation_method`）：
 * 决定一张费用单的本位币金额如何分摊到采购单各行 SKU。
 */
enum class CostAllocationMethod(val description: String) {
    BY_AMOUNT("按未税货款金额比例分摊"),
    BY_QUANTITY("按数量平均分摊"),
    BY_WEIGHT("按自定义权重比例分摊"),
}
