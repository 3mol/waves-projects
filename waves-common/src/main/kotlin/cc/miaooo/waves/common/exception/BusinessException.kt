package cc.miaooo.waves.common.exception

class BusinessException(
    val code: Int = 500,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause) {
    companion object {
        const val GOODS_NOT_FOUND = 1001
        const val INSUFFICIENT_STOCK = 1002
        const val ORDER_NOT_FOUND = 2001
        const val INVALID_ORDER_STATUS = 2002
        const val SETTLEMENT_NOT_FOUND = 3001
    }
}
