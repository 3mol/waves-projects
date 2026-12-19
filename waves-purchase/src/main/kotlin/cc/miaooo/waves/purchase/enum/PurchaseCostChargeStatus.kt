package cc.miaooo.waves.purchase.enum

/** 采购附加费用单状态（`purchase_cost_charge.status`）。 */
enum class PurchaseCostChargeStatus {
    /** 已录入未过账：可编辑前试算、可过账。 */
    DRAFT,

    /** 已过账：已分摊到采购单/收货单行成本并生成往来结算明细。 */
    POSTED,

    /** 已被红字费用单全额红冲（原单终态）。 */
    REVERSED,
}
