package cc.miaooo.waves.common.enum

enum class SettlementStatus(val description: String) {
    PENDING("待结算"),
    SETTLED("已结算"),
    FAILED("结算失败")
}
