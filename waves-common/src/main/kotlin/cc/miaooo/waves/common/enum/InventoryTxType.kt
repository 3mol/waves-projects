package cc.miaooo.waves.common.enum

enum class InventoryTxType {
    PURCHASE_INBOUND,
    ORDER_LOCK,
    ORDER_UNLOCK,
    ORDER_OUTBOUND,
    RETURN_INBOUND,
    TRANSFER_IN,
    TRANSFER_OUT,
    TRANSFER_IN_TRANSIT,
    ADJUSTMENT,
    QUALITY_HOLD,
    QUALITY_RELEASE,
    // 阶段 3 第 3 站追加：采购退货出库专用类型，供库存服务替换此前误记的 TRANSFER_OUT（接线在后续步骤）
    PURCHASE_RETURN_OUT
}
