package cc.miaooo.waves.ordersync.spi

import java.time.Instant

/**
 * 通用增量拉取游标。`opaqueToken` 供 cursor-based API（如 Shopify link cursor / Amazon NextToken）扩展使用。
 */
data class SyncCursor(
    val timestamp: Instant? = null,
    val lastId: String? = null,
    val opaqueToken: String? = null,
)
