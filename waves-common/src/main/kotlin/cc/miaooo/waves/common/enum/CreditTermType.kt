package cc.miaooo.waves.common.enum

/**
 * 往来方账期类型（`counterparty_credit_term.term_type`），
 * 决定结算单到期日 `dueDate` 的计算规则（见 docs/phase3-step3-finance-settlement-plan.md §5.2）。
 */
enum class CreditTermType(val description: String) {
    PREPAID("预付或现结：到期日等于账期截止日"),
    NET_DAYS("出账后 N 天：到期日等于账期截止日加 netDays"),
    MONTHLY_CLOSE("月结：次月固定付款日"),
}
