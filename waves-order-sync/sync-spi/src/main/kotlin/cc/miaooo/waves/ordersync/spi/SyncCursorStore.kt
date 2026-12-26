package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform

data class CursorRecord(
    val adapterKey: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val cursorTimestamp: String? = null,
    val lastOrderId: String? = null,
)

/**
 * 游标持久化端口，供平台适配器模块在不依赖 JPA/DB 实现的情况下读写增量拉取游标。
 */
interface SyncCursorStore {
    fun findByAdapterKey(adapterKey: String): CursorRecord?
    fun save(record: CursorRecord): CursorRecord
}
