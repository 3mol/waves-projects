package cc.miaooo.waves.common.enum

/** 调拨履约单状态机（docs/transfer-ddd/03-fulfillment-aggregate.md §6） */
enum class TransferFulfillmentStatus {
    PENDING,
    WAREHOUSE_PROCESSING,
    WAIT_TRANSPORT,
    DISPATCHING,
    IN_TRANSIT,
    COMPLETED,
    CANCELLED
}
