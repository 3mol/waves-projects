package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.repository.InventoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaInventoryRepositoryInner : JpaRepository<Inventory, Long> {
    fun findByWarehouseCodeAndSkuCode(warehouseCode: String, skuCode: String): Inventory?
    fun findByWarehouseCode(warehouseCode: String): List<Inventory>
    fun findBySkuCode(skuCode: String): List<Inventory>
}

@Repository
@Profile("db")
class JpaInventoryRepositoryAdapter(
    private val inner: JpaInventoryRepositoryInner,
) : InventoryRepository {

    override fun findByKey(warehouseCode: String, skuCode: String): Inventory? =
        inner.findByWarehouseCodeAndSkuCode(warehouseCode, skuCode)

    override fun save(inventory: Inventory): Inventory = inner.save(inventory)

    override fun listByWarehouse(warehouseCode: String): List<Inventory> =
        inner.findByWarehouseCode(warehouseCode)

    override fun listBySku(skuCode: String): List<Inventory> = inner.findBySkuCode(skuCode)

    override fun findAll(): List<Inventory> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Inventory> = inner.findAll(pageable)
}
