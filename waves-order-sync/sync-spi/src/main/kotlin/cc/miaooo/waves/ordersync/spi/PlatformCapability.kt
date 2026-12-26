package cc.miaooo.waves.ordersync.spi

enum class PlatformCapability {
    PULL_PRODUCTS,
    PULL_ORDERS,
    PUSH_TRACKING,
    PUSH_SELLABLE_STOCK,
    PUSH_ORDER_CANCEL,
    PUSH_PRODUCTS,
}
