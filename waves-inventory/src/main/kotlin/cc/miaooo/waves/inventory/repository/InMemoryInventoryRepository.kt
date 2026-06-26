package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.inventory.entity.Inventory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository
import java.util.concurrent.ConcurrentHashMap

@Repository
@Profile("in-memory")
class InMemoryInventoryRepository : InventoryRepository {

    private val store = ConcurrentHashMap<String, Inventory>()

    override fun findByKey(warehouseCode: String, skuCode: String): Inventory? =
        store[key(warehouseCode, skuCode)]

    override fun save(inventory: Inventory): Inventory {
        val k = key(inventory.warehouseCode, inventory.skuCode)
        store[k] = inventory
        return inventory
    }

    override fun listByWarehouse(warehouseCode: String): List<Inventory> =
        store.values.filter { it.warehouseCode == warehouseCode }.toList()

    override fun listBySku(skuCode: String): List<Inventory> =
        store.values.filter { it.skuCode == skuCode }.toList()

    override fun findAll(): List<Inventory> = store.values.toList()

    private fun key(warehouseCode: String, skuCode: String) = "$warehouseCode|$skuCode"
}
