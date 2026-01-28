package cc.miaooo.waves.common.enum

enum class OrderStatus(val description: String) {
    PENDING("待支付"),
    PAID("已支付"),
    COMPLETED("已完成"),
    CANCELLED("已取消")
}
