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
        val wh = warehouseCode?.takeIf { it.isNotBlank() }
        val sku = skuCode?.takeIf { it.isNotBlank() }
        return store.values
            .filter { tx ->
                (wh == null || tx.warehouseCode == wh) &&
                    (sku == null || tx.skuCode == sku)
            }
            .sortedByDescending { it.id }
    }

    override fun findByWarehouseAndSku(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryTransaction> {
        val filtered = listByWarehouseAndSku(warehouseCode, skuCode)
        val from = pageable.offset.toInt().coerceAtMost(filtered.size)
        val to = (from + pageable.pageSize).coerceAtMost(filtered.size)
        val content = if (from >= to) emptyList() else filtered.subList(from, to)
        return PageImpl(content, pageable, filtered.size.toLong())
    }

    override fun findAll(pageable: Pageable): Page<InventoryTransaction> =
        findByWarehouseAndSku(null, null, pageable)
}
