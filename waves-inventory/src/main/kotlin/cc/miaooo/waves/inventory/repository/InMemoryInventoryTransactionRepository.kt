package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.inventory.entity.InventoryTransaction
import org.springframework.context.annotation.Profile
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
}
