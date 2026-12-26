package cc.miaooo.waves.ordersync.cursor.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.ordersync.cursor.entity.OrderSyncCursor
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryOrderSyncCursorRepository :
    InMemoryRepository<OrderSyncCursor>(),
    OrderSyncCursorRepository {

    override fun findByAdapterKey(adapterKey: String): OrderSyncCursor? =
        store.values.find { it.adapterKey == adapterKey }
}
