package cc.miaooo.waves.purchase.enum

/** 采购事后价差调账单状态（`purchase_price_adjustment.status`）。 */
enum class PurchasePriceAdjustmentStatus {
    /** 已录入未过账：可取消。 */
    DRAFT,

    /** 已过账：已通过 Outbox 扇出存货成本调整与结算调账事件。 */
    POSTED,

    /** 草稿被作废（终态，未产生任何成本与结算影响）。 */
    CANCELLED,
}
