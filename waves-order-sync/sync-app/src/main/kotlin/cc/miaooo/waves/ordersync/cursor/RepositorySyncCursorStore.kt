package cc.miaooo.waves.ordersync.cursor

import cc.miaooo.waves.ordersync.cursor.entity.OrderSyncCursor
import cc.miaooo.waves.ordersync.cursor.repository.OrderSyncCursorRepository
import cc.miaooo.waves.ordersync.spi.CursorRecord
import cc.miaooo.waves.ordersync.spi.SyncCursorStore
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * [SyncCursorStore] SPI 端口的宿主适配器，桥接至 [OrderSyncCursorRepository]。
 */
@Component
@Transactional
class RepositorySyncCursorStore(
    private val cursorRepository: OrderSyncCursorRepository,
) : SyncCursorStore {

    @Transactional(readOnly = true)
    override fun findByAdapterKey(adapterKey: String): CursorRecord? =
        cursorRepository.findByAdapterKey(adapterKey)?.let { entity ->
            CursorRecord(
                adapterKey = entity.adapterKey,
                salesPlatform = entity.salesPlatform,
                shopCode = entity.shopCode,
                cursorTimestamp = entity.cursorTimestamp,
                lastOrderId = entity.lastOrderId,
            )
        }

    override fun save(record: CursorRecord): CursorRecord {
        val entity = cursorRepository.findByAdapterKey(record.adapterKey) ?: OrderSyncCursor().apply {
            this.adapterKey = record.adapterKey
        }
        entity.salesPlatform = record.salesPlatform
        entity.shopCode = record.shopCode
        entity.cursorTimestamp = record.cursorTimestamp
        entity.lastOrderId = record.lastOrderId
        val saved = cursorRepository.save(entity)
        return CursorRecord(
            adapterKey = saved.adapterKey,
            salesPlatform = saved.salesPlatform,
            shopCode = saved.shopCode,
            cursorTimestamp = saved.cursorTimestamp,
            lastOrderId = saved.lastOrderId,
        )
    }
}
