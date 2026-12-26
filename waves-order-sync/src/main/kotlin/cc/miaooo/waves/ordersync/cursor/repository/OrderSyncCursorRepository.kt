package cc.miaooo.waves.ordersync.cursor.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.cursor.entity.OrderSyncCursor

interface OrderSyncCursorRepository : Repository<OrderSyncCursor, Long> {
    fun findByAdapterKey(adapterKey: String): OrderSyncCursor?
}
