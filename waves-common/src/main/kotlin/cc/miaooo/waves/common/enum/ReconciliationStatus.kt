package cc.miaooo.waves.common.enum

/**
 * 对账单状态（`reconciliation_statement.status`），
 * 流转：DRAFT -> SENT -> DISPUTED -> CONFIRMED，CANCELLED 为终态作废。
 */
enum class ReconciliationStatus(val description: String) {
    DRAFT("草稿"),
    SENT("已发出待对方确认"),
    DISPUTED("存在差异争议"),
    CONFIRMED("双方已确认"),
    CANCELLED("已作废"),
}
