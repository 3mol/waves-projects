package cc.miaooo.waves.common.enum

enum class SettlementSourceType {
    PURCHASE_INBOUND,
    PURCHASE_RETURN,
    SHIPMENT_FREIGHT,
    SALES_ORDER,
    // 阶段 3 第 3 站结算增强追加：新常量只追加在末尾，保持既有常量 ordinal 不变
    PURCHASE_EXTRA_COST,
    PURCHASE_PRICE_ADJUSTMENT,
    TRANSFER_FREIGHT,
    MANUAL_ADJUSTMENT
}
