package cc.miaooo.waves.common.enum

/**
 * 存货成本凭证类型（`inventory_cost_ledger.entry_type`）：
 * append-only 成本凭证流的分类，前 8 类对应常规出入库业务，后 4 类为对存货价格快照的调整类凭证。
 */
enum class CostLedgerEntryType(val description: String) {
    PURCHASE_INBOUND("采购入库"),
    SALES_OUTBOUND("销售出库"),
    PURCHASE_RETURN_OUT("采购退货出库"),
    TRANSFER_OUT("调拨出库"),
    TRANSFER_IN("调拨入库"),
    RETURN_INBOUND("销退入库"),
    STOCK_ADJUST_IN("盘盈或手工入库"),
    STOCK_ADJUST_OUT("盘亏或手工出库"),
    RED_REVERSAL("红冲"),
    BLUE_DEDUCTION("蓝减"),
    BLUE_SUPPLEMENT("蓝补"),
    MANUAL_REVALUATION("人工重估"),
}
