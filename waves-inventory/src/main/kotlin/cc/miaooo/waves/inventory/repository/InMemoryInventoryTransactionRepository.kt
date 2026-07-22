package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.inventory.entity.InventoryTransaction
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("in-memory")
class InMemoryInventoryTransactionRepository : InventoryTransactionRepository {

    private val store = ConcurrentHashMap<Long, InventoryTransaction>()
    private val idGenerator = AtomicLong(1)

    override fun save(tx: InventoryTransaction): InventoryTransaction {
        if (tx.id == null) tx.id = idGenerator.getAndIncrement()
        store[tx.id!!] = tx
        return tx
    }

    override fun listByWarehouseAndSku(warehouseCode: String?, skuCode: String?): List<InventoryTransaction> {
        return store.values
            .filter { tx ->
                (warehouseCode == null || tx.warehouseCode == warehouseCode) &&
                    (skuCode == null || tx.skuCode == skuCode)
            }
            .sortedByDescending { it.id }
    }

    override fun findAll(pageable: Pageable): Page<InventoryTransaction> {
        val all = store.values.sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        val content = if (from >= to) emptyList() else all.subList(from, to)
        return PageImpl(content, pageable, all.size.toLong())
    }
}
