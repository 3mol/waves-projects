package cc.miaooo.waves.common.enum

/**
 * 成本差异台账类型（`cost_variance_entry.variance_type`）：
 * 承载无法直接消化进当前在库快照的差异额，保证
 * 「入库总投入 = 在库余额 + 累计出库结转 + 累计差异净额」恒等式。
 */
enum class CostVarianceType(val description: String) {
    MISSING_COST_BASIS("缺少成本依据：出入库未透传成本时的差异告警"),
    PURCHASE_RETURN_VARIANCE("采购退货价差：退货成本与在库结存不一致的差额"),
    SOLD_PORTION_VARIANCE("已售部分差异：按在库留存比例分摊后归属已出库部分的调账额"),
    NEGATIVE_FLOOR_VARIANCE("负成本触底差异：防负保护后无法吸收的缺口"),
    ZERO_STOCK_VARIANCE("零库存差异：库存已售空时发生的调账额"),
    RETROACTIVE_COGS_ADJUSTMENT("追溯重放 COGS 调整：重放前后历史出库结转成本的差额"),
}
