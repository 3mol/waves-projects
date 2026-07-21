package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.inventory.entity.Inventory
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

/**
 * 库存主表仓储。键为 (warehouseCode, skuCode) 复合业务键，
 * 不继承通用 Repository<Inventory, Long> —— 主键语义是业务键而非自增 id。
 * getOrCreate 的"取或存"由服务层组合（保证 synchronized 语义留在服务层）。
 */
interface InventoryRepository {

    fun findByKey(warehouseCode: String, skuCode: String): Inventory?

    fun save(inventory: Inventory): Inventory

    fun listByWarehouse(warehouseCode: String): List<Inventory>

    fun listBySku(skuCode: String): List<Inventory>

    fun findAll(): List<Inventory>

    fun findAll(pageable: Pageable): Page<Inventory>
}
