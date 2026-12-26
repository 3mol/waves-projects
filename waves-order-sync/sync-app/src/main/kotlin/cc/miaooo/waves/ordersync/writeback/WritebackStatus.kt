package cc.miaooo.waves.ordersync.writeback

enum class WritebackStatus {
    FULFILLMENT_CREATED,
    SUCCESS,
    FAILED,
    SKIPPED_UNSUPPORTED,
}
