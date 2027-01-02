package cc.miaooo.waves.ordersync.writeback.repository

import cc.miaooo.waves.ordersync.writeback.WritebackStatus
import cc.miaooo.waves.ordersync.writeback.entity.FulfillmentWritebackRecord
import cc.miaooo.waves.ordersync.writeback.entity.OrderCancelWritebackRecord
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("!db")
class InMemoryFulfillmentWritebackRecordRepository : FulfillmentWritebackRecordRepository {

    private val store = ConcurrentHashMap<Long, FulfillmentWritebackRecord>()
    private val seq = AtomicLong(1L)

    override fun save(entity: FulfillmentWritebackRecord): FulfillmentWritebackRecord {
        if (entity.id == null) {
            entity.id = seq.getAndIncrement()
            entity.prePersist()
        } else {
            entity.preUpdate()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): FulfillmentWritebackRecord? = store[id]

    override fun findAll(): List<FulfillmentWritebackRecord> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<FulfillmentWritebackRecord> {
        val all = store.values.sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        return PageImpl(all.subList(from, to), pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean = store.remove(id) != null

    override fun findByPackageCode(packageCode: String): FulfillmentWritebackRecord? =
        store.values.firstOrNull { it.packageCode == packageCode.trim() }

    override fun search(
        shopCode: String?,
        status: WritebackStatus?,
        packageCode: String?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): Page<FulfillmentWritebackRecord> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normPkg = packageCode?.trim()?.takeIf { it.isNotEmpty() }
        val normSo = salesOrderCode?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { status == null || it.status == status }
            .filter { normPkg == null || it.packageCode == normPkg }
            .filter { normSo == null || it.salesOrderCode == normSo }
            .sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(filtered.size)
        val to = (from + pageable.pageSize).coerceAtMost(filtered.size)
        return PageImpl(filtered.subList(from, to), pageable, filtered.size.toLong())
    }
}

@Repository
@Profile("!db")
class InMemoryOrderCancelWritebackRecordRepository : OrderCancelWritebackRecordRepository {

    private val store = ConcurrentHashMap<Long, OrderCancelWritebackRecord>()
    private val seq = AtomicLong(1L)

    override fun save(entity: OrderCancelWritebackRecord): OrderCancelWritebackRecord {
        if (entity.id == null) {
            entity.id = seq.getAndIncrement()
            entity.prePersist()
        } else {
            entity.preUpdate()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): OrderCancelWritebackRecord? = store[id]

    override fun findAll(): List<OrderCancelWritebackRecord> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<OrderCancelWritebackRecord> {
        val all = store.values.sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        return PageImpl(all.subList(from, to), pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean = store.remove(id) != null

    override fun findBySalesOrderCode(salesOrderCode: String): OrderCancelWritebackRecord? =
        store.values.firstOrNull { it.salesOrderCode == salesOrderCode.trim() }

    override fun search(
        shopCode: String?,
        status: WritebackStatus?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): Page<OrderCancelWritebackRecord> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSo = salesOrderCode?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { status == null || it.status == status }
            .filter { normSo == null || it.salesOrderCode == normSo }
            .sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(filtered.size)
        val to = (from + pageable.pageSize).coerceAtMost(filtered.size)
        return PageImpl(filtered.subList(from, to), pageable, filtered.size.toLong())
    }
}
