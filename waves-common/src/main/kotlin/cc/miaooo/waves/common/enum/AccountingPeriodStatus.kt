package cc.miaooo.waves.common.enum

/**
 * 成本会计期间状态（`cost_accounting_period.status`）：
 * 期间一旦 [CLOSED]，其期末价格快照与期内流水即被永久冻结。
 */
enum class AccountingPeriodStatus(val description: String) {
    OPEN("开放：可写入成本凭证、可重放"),
    CLOSING("关账中"),
    CLOSED("已关账：期末快照冻结，禁止追溯重放"),
}
