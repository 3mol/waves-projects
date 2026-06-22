package cc.miaooo.waves.common.enum

enum class InventoryTxType {
    PURCHASE_INBOUND,
    ORDER_LOCK,
    ORDER_UNLOCK,
    ORDER_OUTBOUND,
    RETURN_INBOUND,
    TRANSFER_IN,
    TRANSFER_OUT,
    ADJUSTMENT,
    QUALITY_HOLD,
    QUALITY_RELEASE
}
